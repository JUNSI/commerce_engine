#!/bin/bash
# Commerce Engine 一键回滚脚本
# Usage: ./rollback.sh <service-name> <previous-image-tag>

set -e

SERVICE=$1
TAG=$2
NAMESPACE=${NAMESPACE:-commerce-engine}

if [ -z "$SERVICE" ] || [ -z "$TAG" ]; then
    echo "Usage: $0 <service-name> <previous-image-tag>"
    echo "Example: $0 order-service v1.2.0"
    exit 1
fi

echo "[Rollback] Rolling back $SERVICE to $TAG..."

# Update deployment image
kubectl set image deployment/$SERVICE \
    $SERVICE=commerce-engine/$SERVICE:$TAG \
    -n $NAMESPACE

# Wait for rollout
kubectl rollout status deployment/$SERVICE -n $NAMESPACE --timeout=300s

# Verify health
HEALTH=$(kubectl get pod -l app=$SERVICE -n $NAMESPACE -o jsonpath='{.items[0].status.phase}')
if [ "$HEALTH" != "Running" ]; then
    echo "[Rollback] ERROR: $SERVICE is not healthy after rollback"
    exit 1
fi

echo "[Rollback] $SERVICE successfully rolled back to $TAG"
