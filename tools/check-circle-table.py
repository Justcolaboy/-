"""Read-only schema and local-transaction probe. Never creates or modifies a table."""
import argparse
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "server"))
from circle_cloud import CloudStore, SCOPE

parser = argparse.ArgumentParser()
parser.add_argument("--probe", action="store_true", help="Explicitly start and abort an empty transaction")
args = parser.parse_args()
store = CloudStore()
client, _ = store.clients()
name = store.settings[2]
description = client.describe_table(name)
schema = description.table_meta.schema_of_primary_key
if schema != [("scope", "STRING"), ("item", "STRING")]:
    raise SystemExit("主键不匹配，请检查表配置")
print("主键校验通过")
if args.probe:
    tx = client.start_local_transaction(name, [("scope", SCOPE)])
    client.abort_transaction(tx)
    print("局部事务启动及放弃成功")
