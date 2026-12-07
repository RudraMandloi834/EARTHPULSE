# ==============================================================================
# EARTHPULSE Phase 13K - Production News Crawler Microservice
# Lightweight, non-root, policy-compliant Scrapy & API container
# ==============================================================================

FROM python:3.13-slim AS builder

WORKDIR /build

RUN apt-get update && apt-get install -y --no-install-recommends \
    gcc \
    libpq-dev \
    curl \
    && rm -rf /var/lib/apt/lists/*

COPY requirements.txt .
RUN pip install --no-cache-dir --user -r requirements.txt


FROM python:3.13-slim AS runner

WORKDIR /app

# Install runtime PostgreSQL client library & curl for healthcheck
RUN apt-get update && apt-get install -y --no-install-recommends \
    libpq5 \
    curl \
    && rm -rf /var/lib/apt/lists/*

# Create unprivileged application user
RUN useradd -m -u 1001 crawler && \
    chown -R crawler:crawler /app

# Copy installed Python packages from builder
COPY --from=builder --chown=crawler:crawler /root/.local /home/crawler/.local
ENV PATH=/home/crawler/.local/bin:$PATH
ENV PYTHONPATH=/app
ENV PYTHONUNBUFFERED=1
ENV PYTHONDONTWRITEBYTECODE=1

# Copy application source
COPY --chown=crawler:crawler . /app

USER crawler

EXPOSE 8090

HEALTHCHECK --interval=30s --timeout=5s --start-period=10s --retries=3 \
    CMD curl -f http://localhost:8090/health || exit 1

# Default entrypoint starts operations REST API
CMD ["python", "crawler/api/server.py"]
