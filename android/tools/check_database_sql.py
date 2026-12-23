#!/usr/bin/env python3
"""Credential-free SQLite regression checks using the actual Room schemas and DAO SQL."""
import json
from pathlib import Path
import re
import sqlite3

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "app/src/main/java/com/micov/wxxyshall"
SCHEMAS = ROOT / "app/schemas/com.micov.wxxyshall.data.local.AppDatabase"


def schema(version):
    return json.loads((SCHEMAS / f"{version}.json").read_text())["database"]


def create(connection, version):
    for entity in schema(version)["entities"]:
        connection.execute(entity["createSql"].replace("${TABLE_NAME}", entity["tableName"]))
        for index in entity["indices"]:
            connection.execute(index["createSql"].replace("${TABLE_NAME}", entity["tableName"]))


def query(method):
    source = (JAVA / "data/local/Daos.kt").read_text()
    # Match one @Query at a time, not from the first annotation through a later DAO method.
    for match in re.finditer(r'@Query\(\s*(?:"""(.*?)"""|"([^"\n]+)")\s*,?\s*\)\s*(?:suspend\s+)?fun\s+(\w+)', source, re.S):
        if match[3] == method:
            return match[1] or match[2]
    raise AssertionError(f"DAO query not found: {method}")


with sqlite3.connect(":memory:") as db, sqlite3.connect(":memory:") as fresh:
    create(db, 1)
    create(fresh, 3)
    db.execute("INSERT INTO targets VALUES ('A|B|C',409,34,'A','B','C','Test',15,'alert','08:00',10,0,1)")
    db.execute("INSERT INTO pending_payments VALUES ('legacy','A|B|C','Test',10,1,'Card','CARDTSM',0,0,'SUBMITTING',0,1)")
    migration = (JAVA / "data/local/AppDatabase.kt").read_text()
    for sql in re.findall(r'db\.execSQL\(\s*"([^"]+)"\s*\)', migration):
        db.execute(sql)
    for entity in schema(3)["entities"]:
        name = entity["tableName"]
        assert sorted(row[1:] for row in db.execute(f"PRAGMA table_info('{name}')")) == sorted(row[1:] for row in fresh.execute(f"PRAGMA table_info('{name}')")), name
    assert db.execute("SELECT colorHex FROM targets WHERE key='A|B|C'").fetchone() == ("",)
    assert db.execute("SELECT ownerAccount,stage FROM pending_payments").fetchone() == ("", "UNKNOWN")
    assert db.execute(query("forAccount"), {"account": "another-account"}).fetchall() == []
    db.executemany("INSERT INTO readings VALUES (?,?,?,?,?,?,?,?,?,?,?)", (
        (i + 1, "A|B|C", "Test", "A", "B", "C", 100 + i, float(i), None, "{}", "{}") for i in range(10005)
    ))
    args = {"key": "A|B|C", "cutoffEpoch": 0}
    recent = db.execute(query("observeByTarget"), args).fetchall()
    assert len(recent) == 500 and recent[-1][1] == 10104
    chart = db.execute(query("observeChart"), args).fetchall()
    assert 2 <= len(chart) <= 500 and chart[-1][1] == 10104
    filtered = db.execute(query("observeChart"), dict(args, cutoffEpoch=10000)).fetchall()
    assert filtered and all(row[1] >= 10000 for row in filtered)
    db.execute("INSERT INTO readings VALUES (10006,'A|B|C','Test','A','B','C',10104,-1,NULL,'{}','{}')")
    latest = db.execute(query("observeLatest")).fetchall()
    assert len(latest) == 1 and latest[0][0] == 10006
    exported = []
    epoch, row_id = -(2**63), 0
    while True:
        batch = db.execute(query("exportBatch"), dict(args, maxId=10006, afterEpoch=epoch, afterId=row_id)).fetchall()
        if not batch:
            break
        exported.extend(batch)
        row_id, epoch = batch[-1][0], batch[-1][6]
    assert len(exported) == 10006 and exported[-1][0] == 10006
    assert db.execute("SELECT COUNT(*) FROM targets").fetchone()[0] == 1
print("PASS: v1→v2→v3 schema equivalence, legacy ownership isolation, >10000 rows, bounded chart, same-second latest, complete keyset export")
