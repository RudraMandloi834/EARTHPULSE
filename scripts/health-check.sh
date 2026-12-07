#!/usr/bin/env bash
set -euo pipefail

# ==============================================================================
# EARTHPULSE Service Health Verification Script
# ==============================================================================

echo "=== EARTHPULSE Health Check ==="

# 1. Check Backend API Endpoint
echo -n "Checking Backend API (http://localhost:8080/api/v1/health)... "
if curl -s -f http://localhost:8080/api/v1/health >/dev/null 2>&1; then
    echo "[ONLINE]"
    curl -s http://localhost:8080/api/v1/health
    echo ""
else
    echo "[OFFLINE / UNREACHABLE]"
fi

# 2. Check Backend Actuator
echo -n "Checking Backend Actuator (http://localhost:8080/actuator/health)... "
if curl -s -f http://localhost:8080/actuator/health >/dev/null 2>&1; then
    echo "[ONLINE]"
    curl -s http://localhost:8080/actuator/health
    echo ""
else
    echo "[OFFLINE / UNREACHABLE]"
fi

# 3. Check Database Container
echo -n "Checking Docker Database Container... "
if docker compose ps --services --filter "status=running" 2>/dev/null | grep -q "postgres"; then
    echo "[ONLINE]"
else
    echo "[NOT RUNNING]"
fi
