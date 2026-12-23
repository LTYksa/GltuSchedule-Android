// Run with Node 22.13+ alongside campus.test.cjs. Uses in-memory SQLite only.
const test = require('node:test');
const assert = require('node:assert/strict');
const { DatabaseSync } = require('node:sqlite');
const { readFileSync } = require('node:fs');
const { join } = require('node:path');

function schema(version) {
    const db = new DatabaseSync(':memory:');
    const { database } = require('../../../schemas/com.ltyksa.gltuschedule.database.AppDatabase/' + version + '.json');
    for (const entity of database.entities) {
        for (const item of [entity, ...(entity.indices || [])]) {
            db.exec(item.createSql.replaceAll('${TABLE_NAME}', entity.tableName));
        }
    }
    return db;
}

test('migration from Room v2 preserves existing data and matches exported v3', () => {
    const db = schema(2);
    const expected = schema(3);
    db.exec("INSERT INTO courses VALUES (9,'原课','老师','A101',1,1,2,1,16,0,'OTHER',2.0,'1,3,5周','1,3,5','')");
    const before = db.prepare('SELECT * FROM courses').all();
    const code = readFileSync(join(__dirname, '../../main/java/com/ltyksa/gltuschedule/database/Migrations.kt'),'utf8')
        .split('val MIGRATION_2_3')[1].split('val ALL')[0];
    for (const stmt of code.matchAll(/execSQL\(\s*"""([\s\S]+?)"""/g)) db.exec(stmt[1]);
    assert.deepEqual(db.prepare('SELECT * FROM courses').all(), before);
    for (const {name} of expected.prepare("SELECT name FROM sqlite_master WHERE type='table'").all()) {
        const query = 'PRAGMA table_info(' + name + ')';
        assert.deepEqual(db.prepare(query).all(), expected.prepare(query).all());
    }
    db.close();
    expected.close();
});
