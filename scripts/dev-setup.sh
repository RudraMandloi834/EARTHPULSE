#!/usr/bin/env bash
set -euo pipefail

# ==============================================================================
# EARTHPULSE Development Environment Setup
# ==============================================================================

echo "======================================================"
echo "  EARTHPULSE — Local Development Environment Setup    "
echo "======================================================"

# Check Docker
if command -v docker >/dev/null 2>&1; then
    echo "[OK] Docker is installed: $(docker --version)"
else
    echo "[WARNING] Docker is not installed or not in PATH."
fi

# Check Java
if command -v java >/dev/null 2>&1; then
    echo "[OK] Java is installed: $(java -version 2>&1 | head -n 1)"
else
    echo "[ERROR] Java 21+ is required for the backend API."
    exit 1
fi

# Check Node
if command -v node >/dev/null 2>&1; then
    echo "[OK] Node.js is installed: $(node -v)"
else
    echo "[ERROR] Node.js 20+ is required for the frontend."
    exit 1
fi

# Prepare environment file
if [ ! -f .env ]; then
    echo "[INFO] Creating .env from .env.example..."
    cp .env.example .env
    echo "[OK] .env created. Review and update values as needed."
else
    echo "[INFO] Existing .env detected."
fi

echo ""
echo "Setup verification completed successfully."
