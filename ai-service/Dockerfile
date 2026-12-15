FROM python:3.12-slim
WORKDIR /app
# Optional extras. "semantic" adds the bge-small embedding model, downloaded at build time so the container
# starts fast and works offline. This layer comes before the code, so code changes don't re-download it.
ARG EXTRAS=""
ENV FASTEMBED_CACHE_PATH=/models
RUN case "$EXTRAS" in *semantic*) pip install --no-cache-dir "fastembed>=0.4" \
      && python -c "from fastembed import TextEmbedding; TextEmbedding('BAAI/bge-small-en-v1.5', cache_dir='/models')" ;; esac
COPY pyproject.toml ./
COPY fashionaist ./fashionaist
RUN if [ -n "$EXTRAS" ]; then pip install --no-cache-dir ".[$EXTRAS]"; else pip install --no-cache-dir .; fi
EXPOSE 8000
CMD ["uvicorn", "fashionaist.main:app", "--host", "0.0.0.0", "--port", "8000"]
