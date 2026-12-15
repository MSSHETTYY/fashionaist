-- Catalogue ---------------------------------------------------------------------------------
-- Products are tenant-scoped. Typed columns carry the attributes the filters and the stylist use;
-- embedding holds a 384-dim text embedding of the product (pgvector) for semantic search and RAG.
CREATE TABLE products (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id    UUID         NOT NULL REFERENCES tenants (id),
    sku          VARCHAR(64)  NOT NULL,
    name         VARCHAR(200) NOT NULL,
    description  TEXT         NOT NULL,
    category     VARCHAR(32)  NOT NULL,          -- GOWN, LEHENGA, SHOES, BAG, JEWELLERY, DUPATTA, OUTERWEAR
    garment      VARCHAR(32),                    -- set for garments only
    silhouette   VARCHAR(32),
    fabric       VARCHAR(32),
    colour_name  VARCHAR(64)  NOT NULL,
    colour_hex   CHAR(7)      NOT NULL,
    occasion     VARCHAR(32)  NOT NULL,          -- WEDDING, FESTIVE, COCKTAIL, CASUAL, PARTY
    price_inr    NUMERIC(10, 2) NOT NULL CHECK (price_inr > 0),
    active       BOOLEAN      NOT NULL DEFAULT true,
    attributes   JSONB        NOT NULL DEFAULT '{}'::jsonb,
    embedding    vector(384),
    embed_model  VARCHAR(64),                    -- model that produced embedding; re-indexed when it changes
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, sku)
);
CREATE INDEX products_tenant_idx   ON products (tenant_id);
CREATE INDEX products_category_idx ON products (category, active);
CREATE INDEX products_embedding_idx ON products USING hnsw (embedding vector_cosine_ops);

-- Image analysis ------------------------------------------------------------------------------
CREATE TABLE images (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    owner_id      UUID         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    storage_key   VARCHAR(200) NOT NULL,
    content_type  VARCHAR(32)  NOT NULL,
    size_bytes    INTEGER      NOT NULL,
    sha256        CHAR(64)     NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX images_owner_idx ON images (owner_id);

CREATE TABLE image_analysis_jobs (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    owner_id      UUID         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    image_id      UUID         NOT NULL REFERENCES images (id) ON DELETE CASCADE,
    image_sha256  CHAR(64)     NOT NULL,         -- cache key: same photo, same result
    status        VARCHAR(16)  NOT NULL,         -- PENDING, RUNNING, DONE, FAILED
    provider      VARCHAR(16),
    is_simulated  BOOLEAN,
    result        JSONB,
    error         TEXT,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX image_jobs_sha_idx ON image_analysis_jobs (image_sha256, status);

-- Designs ---------------------------------------------------------------------------------------
-- One canonical DesignSpec per version, stored as JSONB. designs.current_version points at the latest.
CREATE TABLE designs (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    owner_id          UUID         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    name              VARCHAR(120) NOT NULL,
    parent_design_id  UUID REFERENCES designs (id) ON DELETE SET NULL,
    current_version   INTEGER      NOT NULL DEFAULT 1,
    tags              TEXT[]       NOT NULL DEFAULT '{}',
    estimated_price   NUMERIC(10, 2) NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX designs_owner_idx ON designs (owner_id, updated_at DESC);

CREATE TABLE design_versions (
    design_id   UUID        NOT NULL REFERENCES designs (id) ON DELETE CASCADE,
    version     INTEGER     NOT NULL,
    spec        JSONB       NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (design_id, version)
);
CREATE INDEX design_versions_spec_idx ON design_versions USING gin (spec);

-- Gamification ----------------------------------------------------------------------------------
-- Challenge rules are data (JSONB) and are evaluated by the server against a saved DesignSpec.
CREATE TABLE challenges (
    id           VARCHAR(48)  PRIMARY KEY,
    title        VARCHAR(120) NOT NULL,
    description  TEXT         NOT NULL,
    rule         JSONB        NOT NULL,
    xp_reward    INTEGER      NOT NULL CHECK (xp_reward > 0),
    active       BOOLEAN      NOT NULL DEFAULT true,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- Append-only ledger. The unique key turns retries and double clicks into no-ops.
CREATE TABLE xp_transactions (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id          UUID         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    amount           INTEGER      NOT NULL,
    reason           VARCHAR(120) NOT NULL,
    source_type      VARCHAR(32)  NOT NULL,
    source_id        VARCHAR(64)  NOT NULL,
    idempotency_key  VARCHAR(160) NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    UNIQUE (user_id, idempotency_key)
);

-- Analytics -------------------------------------------------------------------------------------
CREATE TABLE analytics_events (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    type        VARCHAR(48) NOT NULL,            -- DESIGN_SAVED, PRODUCT_VIEWED, SEARCH, ORDER_SUBMITTED
    user_id     UUID,
    tenant_id   UUID,
    payload     JSONB       NOT NULL DEFAULT '{}'::jsonb,
    is_seeded   BOOLEAN     NOT NULL DEFAULT false,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX analytics_events_type_idx ON analytics_events (type, created_at);

-- Custom orders ---------------------------------------------------------------------------------
CREATE TABLE orders (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    customer_id      UUID         NOT NULL REFERENCES users (id),
    tenant_id        UUID         NOT NULL REFERENCES tenants (id),
    design_id        UUID         NOT NULL REFERENCES designs (id),
    design_version   INTEGER      NOT NULL,
    status           VARCHAR(16)  NOT NULL,
    estimated_price  NUMERIC(10, 2) NOT NULL,
    note             TEXT,
    idempotency_key  VARCHAR(100) NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    UNIQUE (customer_id, idempotency_key)
);
CREATE INDEX orders_tenant_idx ON orders (tenant_id, status);

CREATE TABLE order_status_history (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id    UUID        NOT NULL REFERENCES orders (id) ON DELETE CASCADE,
    from_status VARCHAR(16),
    to_status   VARCHAR(16) NOT NULL,
    changed_by  UUID        NOT NULL REFERENCES users (id),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- RAG knowledge base ----------------------------------------------------------------------------
-- Chunks of the style guides in resources/knowledge, embedded with the same model as products.
-- content_sha lets ingestion skip unchanged chunks on restart.
CREATE TABLE knowledge_chunks (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    source       VARCHAR(120) NOT NULL,          -- file name, e.g. colour-theory.md
    heading      VARCHAR(200) NOT NULL,
    content      TEXT         NOT NULL,
    content_sha  CHAR(64)     NOT NULL UNIQUE,
    embedding    vector(384)  NOT NULL,
    embed_model  VARCHAR(64)  NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX knowledge_chunks_embedding_idx ON knowledge_chunks USING hnsw (embedding vector_cosine_ops);

-- Seed challenges ---------------------------------------------------------------------------------
INSERT INTO challenges (id, title, description, rule, xp_reward) VALUES
('monochrome-look', 'Monochrome look',
 'Design a look where every palette colour is a shade of one hue.',
 '{"type":"MONOCHROME","maxDeltaE":10}', 50),
('gown-under-5000', 'Gown under ₹5,000',
 'Design a gown whose estimate is below ₹5,000.',
 '{"type":"PRICE_BELOW","garment":"GOWN","maxPrice":5000}', 40),
('wedding-guest', 'Wedding guest look',
 'Tag a design WEDDING and style it with shoes, a bag and jewellery.',
 '{"type":"FULLY_STYLED","tag":"WEDDING"}', 60),
('three-one-fabric', 'Three outfits, one fabric',
 'Save three designs in the same fabric.',
 '{"type":"SAME_FABRIC_COUNT","count":3}', 80),
('festive-collection', 'Festive collection',
 'Save three designs tagged FESTIVE across at least two garment types.',
 '{"type":"TAGGED_COLLECTION","tag":"FESTIVE","count":3,"garmentTypes":2}', 100);
