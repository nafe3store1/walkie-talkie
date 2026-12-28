#!/bin/bash
cd /workspace/walkie
CF=$(cat .cf_token)
AC=bd17d70fb7629497d603a773a4ce205b
DB=51abbcac-2c46-4197-bdcf-6c28599decc6
python3 - "$DB" > /tmp/meta.json <<'PY'
import json,sys
db=sys.argv[1]
meta={
  "main_module":"worker.js",
  "compatibility_date":"2024-11-01",
  "bindings":[
    {"type":"d1","name":"DB","id":db},
    {"type":"durable_object_namespace","name":"ROOM","class_name":"Room"}
  ]
}
print(json.dumps(meta))
PY
curl -s -X PUT "https://api.cloudflare.com/client/v4/accounts/$AC/workers/scripts/walkie" \
  -H "Authorization: Bearer $CF" \
  -F "metadata=</tmp/meta.json;type=application/json" \
  -F "worker.js=@worker.js;type=application/javascript+module" \
  | python3 -c 'import sys,json;d=json.load(sys.stdin);print("deployed" if d.get("success") else json.dumps(d.get("errors"))[:500])'
