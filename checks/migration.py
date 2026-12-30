"""Compare v1 -> v2 -> v3 upgrade SQL with Room's generated v3 schema and indexes on SQLite."""
from pathlib import Path
import re
import sqlite3

root = Path(__file__).resolve().parents[1] / "app"
old = sqlite3.connect(":memory:")
new = sqlite3.connect(":memory:")
generated = (root / "build/generated/source/kapt/debug/app/mailalert/Vault_Impl.java").read_text()

for statement in re.findall(r'db\.execSQL\("(CREATE (?:TABLE|INDEX) IF NOT EXISTS [^"]+)"\)', generated):
    new.execute(statement)
    if "CREATE TABLE" in statement:
        if "`Entry`" in statement:
            old.execute(statement.split(", `pinned`")[0] + ", PRIMARY KEY(`id`))")
        if "`Seen`" in statement:
            old.execute(statement)

old.execute("INSERT INTO Entry VALUES('fixture',1,'Test',1,1234,'4321','UPI','Synthetic','X001')")

source = (root / "src/main/java/app/mailalert/Store.kt").read_text()
pending_fields = []
for line in source.splitlines():
    stripped = line.strip()
    if "for (field in listOf(" in stripped:
        pending_fields = re.findall(r'"(\w+)"', stripped)
        continue
    if 'db.execSQL("' not in stripped:
        if stripped == "}":
            pending_fields = []
        continue
    query = stripped.split('db.execSQL("')[1].rsplit('")', 1)[0]
    for field in pending_fields or [""]:
        old.execute(query.replace("$field", field))

for name in ("Entry", "Seen", "Reminder", "Pending"):
    sql = f"PRAGMA table_info({name})"
    old_cols = old.execute(sql).fetchall()
    new_cols = new.execute(sql).fetchall()
    assert old_cols == new_cols and new_cols, f"Table mismatch for {name}: {old_cols} != {new_cols}"


def index_signature(conn, table):
    result = {}
    for row in conn.execute(f"PRAGMA index_list({table})").fetchall():
        idx_name = row[1]
        if idx_name.startswith("sqlite_autoindex_"):
            continue
        cols = [info[2] for info in conn.execute(f"PRAGMA index_info(`{idx_name}`)").fetchall()]
        result[idx_name] = (row[2], cols)
    return result


old_indexes = index_signature(old, "Entry")
new_indexes = index_signature(new, "Entry")
assert old_indexes == new_indexes and len(new_indexes) == 3, f"Index mismatch: {old_indexes} != {new_indexes}"
assert old.execute("SELECT amount, event FROM Entry").fetchone() == (1234, "Legacy")
print("Migrated row retained, four table definitions and three Entry indexes match Room v3.")
