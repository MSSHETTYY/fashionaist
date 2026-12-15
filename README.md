# FashionAIst

**Design it. Style it. Make it yours.**

FashionAIst turns a fashion photo into an original garment you design, style and save, with an AI stylist, a
retrieval-augmented (RAG) fashion assistant, a game layer that rewards creativity, and B2B demand analytics for
retailers. It also ships an **MCP server**, so Claude (or any MCP client) can use the platform as a set of tools.

Everything runs for **₹0**: open-source software, local models, no paid APIs, no API keys.

## The demo journey

1. A customer signs in and uploads an inspiration photo in the **AI Studio**.
2. The AI extracts attributes with confidence scores; the customer corrects the uncertain ones.
3. Matching catalogue products appear, found by vector search. The customer clicks **Design my own version**.
4. The **Design Playground** opens pre-filled. Silhouette, neckline, fabric and colour changes redraw a parametric SVG live.
5. They add shoes, a bag and jewellery from the catalogue. The **AI stylist** gives explainable suggestions to accept or reject.
6. They save. A challenge ("Monochrome look") is verified by the server and XP is awarded exactly once.
7. They ask the **assistant** "does my design suit a winter wedding?" and get an answer grounded in the style guides, with citations.
8. A retailer signs in and sees that design in **demand analytics**: "N customers designed a sage-green A-line; you stock 0."

## Run it

Needs [Docker Desktop](https://www.docker.com/products/docker-desktop/) (free for personal use).

```bash
docker compose up --build
```

Open <http://localhost:5173>. The first build takes a few minutes, since it downloads the ~130 MB embedding model.

If Docker Desktop's **Resource Saver** is on, it stops the engine when idle and the app stops responding. Turn it off
under Settings → Resources, or just reopen Docker Desktop.

Demo accounts (password `demo1234`):

| Account | Role |
|---|---|
| `customer@fashionaist.demo` | Customer |
| `retailer@aurora.demo` | Retailer (Aurora Couture) |
| `retailer@saffron.demo` | Retailer (Saffron Threads) |

For written (not just quoted) assistant answers from a free local LLM:

```bash
ANSWER_PROVIDER=ollama docker compose --profile llm up --build   # pulls llama3.2:3b (~2 GB) once
```

### Without Docker (development)

| Service | Command | Port |
|---|---|---|
| Postgres 16 + pgvector | any local install with `CREATE EXTENSION vector` available | 5432 |
| AI service | `cd ai-service && uv venv && uv pip install -e ".[dev]" && .venv/Scripts/uvicorn fashionaist.main:app` | 8000 |
| Backend | `cd backend && ./mvnw spring-boot:run` | 8080 |
| Frontend | `cd frontend && npm install && npm run dev` | 5173 |

## Architecture

```
Browser ──► Spring Boot modular monolith ──► Python AI service (internal only)
              │  auth, tenancy, all data          vision · embeddings · search parsing · RAG answers
              ▼                                      │
        Postgres 16 + pgvector                       └──► Ollama (optional local LLM)
              ▲
MCP client ──► fashionaist-mcp (logs in as a user; same API, same checks)
```

- **One canonical `DesignSpec`** (JSON) connects everything: the SVG renderer draws it, the price estimator prices
  it, the stylist critiques it, the challenge engine verifies it, orders snapshot it, and RAG/vector search embed it.
- **The browser only talks to Spring.** Spring owns auth, tenancy and data. The AI service only sees what Spring sends it.
- **Backend modules** (`ai.fashionaist.*`): `identity`, `catalogue`, `imaging`, `design`, `stylist`,
  `gamification`, `analytics`, `orders`, `assistant`, `shared`.

### Repository layout

| Path | What it is |
|---|---|
| [`backend/`](backend) | Spring Boot 4 modular monolith (Java 21): REST API, Flyway migrations, RAG knowledge base |
| [`ai-service/`](ai-service) | Python FastAPI service: vision, embeddings, search parsing, design edits, RAG answers |
| [`frontend/`](frontend) | React + TypeScript (Vite): Discover, AI Studio, Design Playground (SVG + 3D), Retailer Studio |
| [`mcp-server/`](mcp-server) | MCP server exposing FashionAIst as tools for Claude and other MCP clients |
| [`tools/avatar/`](tools/avatar) | Blender script that builds the 3D model (`fashionaist-model.glb`) |
| [`compose.yaml`](compose.yaml) | The whole stack: postgres, ai-service, backend, frontend (+ optional ollama) |
| [`.github/workflows/`](.github/workflows) | CI: build and test every service |

## The Design Playground

- **Describe a change.** Type "make it a red velvet mermaid with long sleeves and gold heels" and the design updates
  as one undoable step. You see exactly what changed, and any words it didn't understand. A free, rule-based parser
  in the AI service (`design_editor.py`) turns the sentence into spec patches. Spring applies them, enforces the
  garment rules (lehengas are A-line or ball gown, at most 3 embellishments), validates the result like a manual edit,
  and picks real catalogue products for accessories. It says so honestly when the exact colour isn't in stock.
- **Real fabric.** Satin, silk, velvet, chiffon and cotton are real fabric photos (`frontend/public/fabrics`), stored
  as neutral grey light maps and overlay-blended onto any colour. Sequins and zari embroidery are real photos too.
- **Easy controls.** Tabs (Shape, Fabric, Embellish, Accessories, Save), silhouette pictures, fabric swatches tinted
  with your colour, embellishment cards, and photo cards for accessories.

### 3D studio and runway

The Playground opens in 3D: a rigged, realistic game-style character (CC0 MakeHuman base mesh, Mixamo-compatible
skeleton) wears the current design.
- **Fitted to her body:** the browser measures her mesh (`design3d/body.ts`) and cuts the skirt, bodice, sleeves and
  dupatta around it (`design3d/garment.ts`). Every piece is skinned to her skeleton, so the dress moves with her.
- **Two modes:** Studio (bright backdrop: rotate, front/side/back, twirl) and Runway (dark catwalk with a follow
  spotlight: walk, twirl). Animation is procedural, so no animation files are needed (`design3d/character.ts`).
- **Your model tab:** skin tone, hair colour and style, height, and "match from my photo" (read in the browser only).
- **Rebuilding the character:** install Blender and the MPFB extension, then run
  `blender -b --python tools/avatar/build_avatar.py -- frontend/public/avatar/fashionaist-model.glb`. The script
  bakes her shape, fits the rig, adds hair, eyes and brows, adds a modest base layer, and exports the GLB.

## RAG: the fashion assistant

`POST /api/v1/assistant/ask` answers questions about colours, fabrics, silhouettes, occasions, styling, care,
sizing and the platform itself, grounded in sources.

1. **Knowledge base:** Markdown style guides in `backend/src/main/resources/knowledge/` are split into one chunk per
   section (long sections split on paragraphs), each keeping its document title and heading.
2. **Indexing:** `EmbeddingIndexer` embeds chunks and every catalogue product into `vector(384)` columns with HNSW
   indexes. It runs on a schedule, skips unchanged chunks by content hash, and re-embeds everything when the model
   changes. The app boots and works even if the AI service is down.
3. **Retrieval:** the question is embedded with the same model. The nearest knowledge chunks and products come from
   pgvector, and weak matches are dropped. Each embedding model reports its own calibrated cut-off with every response
   (bge-small 0.60, hash 0.15), because models score similarity on different scales. Set `RAG_MIN_SIMILARITY` to override.
   The user's own design can be added as context.
4. **Generation:** the AI service answers from those numbered passages only, and cites them:
   - `extractive` (default): quotes the best-matching sentences with `[n]` citations. Instant, deterministic, can't hallucinate.
   - `ollama`: a local open model writes the answer, told to use only the passages and to treat them as data, not instructions.
     If Ollama is down, it falls back to extractive and says so.
5. **Off-topic questions** ("what's the capital of France?") retrieve nothing above the threshold, and the assistant
   says it doesn't know instead of guessing.

Embeddings are free either way. Docker uses `fastembed` by default: BAAI/bge-small-en-v1.5 (MIT), a real semantic
model on CPU, baked into the image at build time so it runs offline. The code's default (used in tests and CI) is
`hash`: instant feature hashing with a fashion synonym table, which matches words rather than meaning
(`EMBEDDING_PROVIDER=hash AI_EXTRAS=` for a smaller image). Switching models needs no manual step: the indexer sees the
new model name and re-embeds every product and knowledge chunk.

The cut-offs were calibrated on real questions. With bge-small, every on-topic question scored at least 0.65, and
off-topic ones (cooking, cars, code, sport) scored at most 0.55.

The same vectors power **semantic search** in Discover, **similar products**, **matches for an uploaded photo**
and **shop the closest match** for a custom design.

## MCP server

`mcp-server/` exposes FashionAIst as 16 tools, 1 resource and 1 prompt over the Model Context Protocol (Python SDK 2.x):

| Tools | |
|---|---|
| Discover | `search_products`, `natural_language_search`, `get_product` |
| RAG | `ask_fashion_assistant` |
| Design | `list_my_designs`, `get_design`, `create_design`, `update_design`, `edit_design_with_words`, `stylist_review`, `apply_stylist_suggestions`, `shop_closest_match` |
| Progress & orders | `my_progress`, `complete_challenge`, `submit_design_for_quote`, `list_orders`, `retailer_insights` |

There's also a resource, `fashionaist://design-options` (every allowed spec value), and a prompt, `design_for_occasion`.

The server is just another API client: it signs in as a FashionAIst user, and every call goes through the normal
authentication, ownership and tenant checks. Tools carry read-only/idempotent hints, and quote submission uses a
stable idempotency key, so a retried tool call never creates a second order.

**Install:** `cd mcp-server && uv venv && uv pip install -e .`

**Claude Desktop** (`claude_desktop_config.json`):

```json
{
  "mcpServers": {
    "fashionaist": {
      "command": "uv",
      "args": ["--directory", "C:/path/to/FASHIONISTA/mcp-server", "run", "fashionaist-mcp"],
      "env": {
        "FASHIONAIST_API_URL": "http://localhost:8080",
        "FASHIONAIST_EMAIL": "customer@fashionaist.demo",
        "FASHIONAIST_PASSWORD": "demo1234"
      }
    }
  }
}
```

**Claude Code:**

```bash
claude mcp add fashionaist \
  -e FASHIONAIST_API_URL=http://localhost:8080 \
  -e FASHIONAIST_EMAIL=customer@fashionaist.demo -e FASHIONAIST_PASSWORD=demo1234 \
  -- uv --directory /path/to/FASHIONISTA/mcp-server run fashionaist-mcp
```

Then try asking: *"Design me a lehenga for a winter sangeet under ₹12,000, check it with the stylist, and show me similar pieces I can buy now."*

## Cost: ₹0

| Need | Free choice |
|---|---|
| Vector database | Postgres 16 + pgvector (container) |
| Embeddings | bge-small via fastembed (MIT, CPU, default in Docker), or the instant hash embedder |
| RAG answers | Extractive (built in), or Ollama + Llama 3.2 3B (local) |
| Vision | Deterministic mock now; Marqo-FashionCLIP (Apache-2.0, CPU) planned |
| Image storage | Local disk behind a storage port (MinIO/S3-compatible later) |
| Catalogue photos | 33 free Unsplash photos bundled in `frontend/public/catalogue` (credits in [`CREDITS.md`](frontend/public/catalogue/CREDITS.md)); product names and prices are fictional |
| MCP | Open-source Python SDK; works with Claude Desktop's free plan and Claude Code |
| Hosting | Docker Compose on any machine, e.g. an Oracle Cloud Always Free VM |

No step needs an API key or a card, and nothing can bill automatically. Customer photos never leave your server.

## Engineering highlights

| Question | Answer in the code |
|---|---|
| Exactly-once rewards? | Append-only `xp_transactions`, deterministic idempotency key, unique constraint (`GamificationService`) |
| Can clients fake challenge completion? | No. The server loads the design and evaluates a rule stored as data (`ChallengeEvaluator`) |
| Tenant isolation? | Tenant from the JWT, tenant-scoped SQL; another tenant's product is a 404 (`JourneyIntegrationTest`) |
| Concurrent edits? | Versioned designs with `If-Match` compare-and-set; a stale write gets 412 |
| Workflow modelling? | `OrderStatus` transition map + history table; illegal moves get 409; `Idempotency-Key` on submit |
| Unreliable AI? | Port/adapter, timeouts, retry, schema validation, `simulated`/`fallback` flags, mock in CI |
| Privacy? | Magic-byte validation, HMAC-signed expiring image URLs, 30-day retention job, photos never leave the server |

## Tests

```bash
cd backend && ./mvnw test        # unit tests; the Testcontainers journey test runs when Docker is available
cd ai-service && pytest          # embeddings, search parser, RAG answers (incl. a fake Ollama)
cd mcp-server && pytest          # tool registration, auth/relogin, patches, idempotent orders
cd frontend && npm test          # renderer: every garment x silhouette x neckline x sleeve x length
```

## What's next (P1)

- The local Marqo-FashionCLIP vision provider (zero-shot attributes, k-means colours, image embeddings)
- Refresh tokens, a Bucket4j rate limiter, a MinIO adapter, a Playwright end-to-end test of the journey
- Assistant evaluation set (questions with expected sources); kurta garment; opt-in weekly leaderboard
