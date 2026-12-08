#!/usr/bin/env bash

echo "=== 1. PROJECT STRUCTURE ==="
find . -maxdepth 4 -not -path '*/.*' -not -path './node_modules*' -not -path './target*' -not -path './build*'

echo -e "\n=== 2. BACKEND: JWT FILTER & SECURITY CONFIG ==="
grep -rnE "OncePerRequestFilter|SecurityFilterChain|notifications/stream" . --include="*.java" -l 2>/dev/null | while read -r file; do
    echo "--- FILE: $file ---"
    cat "$file"
    echo ""
done

echo -e "\n=== 3. FRONTEND: STREAM & SYNC HANDLERS ==="
grep -rnE "notifications/stream|EventSource|splitLedgerApi|sync" . --include="*.ts" --include="*.tsx" -l 2>/dev/null | while read -r file; do
    echo "--- FILE: $file ---"
    cat "$file"
    echo ""
done
