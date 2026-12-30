"""Compare the v1 upgrade SQL with Room's generated v2 schema on SQLite."""
from pathlib import Path
import sqlite3,re
root=Path(__file__).resolve().parents[1]/'app'
old=sqlite3.connect(':memory:')
new=sqlite3.connect(':memory:')
generated=(root/'build/generated/source/kapt/debug/app/mailalert/Vault_Impl.java').read_text()
for statement in re.findall(r'db.execSQL\("(CREATE TABLE IF NOT EXISTS [^"]+)"\)',generated):
    new.execute(statement)
    if '`Entry`' in statement:
        old.execute(statement.split(', `pinned`')[0]+', PRIMARY KEY(`id`))')
    if '`Seen`' in statement: old.execute(statement)
old.execute("INSERT INTO Entry VALUES('fixture',1,'Test',1,1234,'4321','UPI','Synthetic','X001')")
source=(root/'src/main/java/app/mailalert/Store.kt').read_text()
for line in source.splitlines():
    if 'db.execSQL("' not in line: continue
    query=line.split('db.execSQL("')[1].rsplit('")',1)[0]
    fields=re.findall(r'"(\w+)"',line.split('db.execSQL')[0])
    for field in fields or ['']: old.execute(query.replace('$field',field))
for name in ('Entry','Seen','Reminder','Pending'):
    sql='PRAGMA table_info('+name+')'
    assert old.execute(sql).fetchall()==new.execute(sql).fetchall() and new.execute(sql).fetchall(),name
assert old.execute('select amount,event from Entry').fetchone()==(1234,'Legacy')
print("Migrated row retained and four table definitions match Room.")
