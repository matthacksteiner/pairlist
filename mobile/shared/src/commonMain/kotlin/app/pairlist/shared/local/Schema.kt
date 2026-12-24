package app.pairlist.shared.local

import app.pairlist.shared.ApiError

// Port of server/app.js. The JS is the source of truth.
// The first local schema has the server columns of its time. Later ones are added in migrateLocal.
const val localSchema = 2
const val localDatabase = "pairlist-local.db"

fun migrateLocal(db: Db) {
	db.transaction {
		val version = db.one("PRAGMA user_version")?.get("user_version") as Long
		if (version > localSchema) throw ApiError(409, "This data comes from a newer version of Pairlist")
		if (version < 1) schema1.forEach(db::exec)
		// What a shared link leads to: {url,by,text,date} as JSON.
		if (version < 2 && db.all("PRAGMA table_info(tasks)").none { it["name"] == "card" }) db.exec("ALTER TABLE tasks ADD COLUMN card TEXT DEFAULT ''")
		db.exec("INSERT INTO users(id,name,theme) SELECT 1,'','' WHERE NOT EXISTS (SELECT 1 FROM users WHERE id=1)")
		if (version < localSchema) db.exec("PRAGMA user_version = $localSchema")
	}
}

private val schema1 = listOf(
	// theme is empty until the account picks a theme on one of its devices.
	"CREATE TABLE IF NOT EXISTS users(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT UNIQUE COLLATE NOCASE,salt TEXT,pw BLOB,logN INTEGER DEFAULT 14,theme TEXT DEFAULT '')",
	"CREATE TABLE IF NOT EXISTS projects(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT,owner INTEGER,todoistKey TEXT,importNotes TEXT)",
	"""
	CREATE TABLE IF NOT EXISTS tasks(
		id INTEGER PRIMARY KEY AUTOINCREMENT,title TEXT,notes TEXT,p INTEGER,u INTEGER,due TEXT,alarm INTEGER,
		priority INTEGER,assigned INTEGER,done INTEGER DEFAULT 0,sent INTEGER DEFAULT 0,v INTEGER DEFAULT 1,
		repeat TEXT DEFAULT '',zone TEXT DEFAULT 'UTC',anchor INTEGER DEFAULT 1,interval INTEGER DEFAULT 1,fromDone INTEGER DEFAULT 0,
		-- Last day of a repetition, empty when it never ends.
		until TEXT DEFAULT '',
		parent INTEGER DEFAULT 0,section TEXT DEFAULT '',labels TEXT DEFAULT '',
		-- Reminder at a place: {name,lat,lon,radius,leave} as JSON.
		place TEXT DEFAULT '',
		-- When the task was completed, 0 while it is open or if unknown.
		doneAt INTEGER DEFAULT 0,
		-- 1 for the copy that a repeating task leaves behind for each finished date.
		past INTEGER DEFAULT 0
	)
	""".trimIndent(),
	"CREATE TABLE IF NOT EXISTS sections(p INTEGER,name TEXT COLLATE NOCASE,UNIQUE(p,name))",
	"CREATE TABLE IF NOT EXISTS notices(id INTEGER PRIMARY KEY AUTOINCREMENT,task INTEGER UNIQUE,u INTEGER,actor TEXT)",
	"CREATE TRIGGER IF NOT EXISTS remove_notice AFTER DELETE ON tasks BEGIN DELETE FROM notices WHERE task=OLD.id; END",
	"CREATE TABLE IF NOT EXISTS todoistUndo(batch TEXT PRIMARY KEY,u INTEGER,expires INTEGER,projects TEXT,snapshot TEXT)",
	// The people besides the owner who share a project, in the order they joined.
	"CREATE TABLE IF NOT EXISTS members(p INTEGER REFERENCES projects(id) ON DELETE CASCADE,u INTEGER,PRIMARY KEY(p,u))",
	"CREATE INDEX IF NOT EXISTS member_projects ON members(u)",

	// Port of server/service.js. The JS is the source of truth.
	"CREATE TABLE IF NOT EXISTS operations(u INTEGER,op TEXT,result TEXT,created INTEGER,PRIMARY KEY(u,op))",
	"CREATE TABLE IF NOT EXISTS projectFavorites(u INTEGER,p INTEGER REFERENCES projects(id) ON DELETE CASCADE,PRIMARY KEY(u,p))",
	"CREATE TABLE IF NOT EXISTS projectPositions(u INTEGER,p INTEGER REFERENCES projects(id) ON DELETE CASCADE,pos INTEGER,PRIMARY KEY(u,p))",
	"CREATE TABLE IF NOT EXISTS projectParents(u INTEGER,p INTEGER REFERENCES projects(id) ON DELETE CASCADE,parent INTEGER REFERENCES projects(id) ON DELETE CASCADE,PRIMARY KEY(u,p))",
	"CREATE TABLE IF NOT EXISTS positions(u INTEGER,task INTEGER REFERENCES tasks(id) ON DELETE CASCADE,pos INTEGER,PRIMARY KEY(u,task))",
	"CREATE TABLE IF NOT EXISTS comments(id INTEGER PRIMARY KEY AUTOINCREMENT,task INTEGER REFERENCES tasks(id) ON DELETE CASCADE,u INTEGER,body TEXT,created INTEGER)",
	"CREATE TABLE IF NOT EXISTS attachments(id INTEGER PRIMARY KEY AUTOINCREMENT,task INTEGER REFERENCES tasks(id) ON DELETE CASCADE,u INTEGER,name TEXT,data BLOB,created INTEGER)",
	"CREATE TABLE IF NOT EXISTS history(id INTEGER PRIMARY KEY AUTOINCREMENT,u INTEGER,p INTEGER,actor TEXT,action TEXT,task INTEGER,title TEXT,created INTEGER)",
	"CREATE INDEX IF NOT EXISTS history_project ON history(p,u,id)",
	"CREATE INDEX IF NOT EXISTS task_comments ON comments(task)",
	"CREATE INDEX IF NOT EXISTS task_files ON attachments(task)",
	"CREATE INDEX IF NOT EXISTS project_children ON projectParents(parent)",
	"""
	CREATE TRIGGER IF NOT EXISTS project_children_up BEFORE DELETE ON projects BEGIN
	 UPDATE projectParents SET parent=(SELECT x.parent FROM projectParents x WHERE x.p=OLD.id AND x.u=projectParents.u) WHERE parent=OLD.id;
	END
	""".trimIndent(),
	"""
	CREATE TRIGGER IF NOT EXISTS member_removed AFTER DELETE ON members BEGIN
	 UPDATE projectParents SET parent=(SELECT x.parent FROM projectParents x WHERE x.p=OLD.p AND x.u=OLD.u) WHERE parent=OLD.p AND u=OLD.u;
	 DELETE FROM projectParents WHERE p=OLD.p AND u=OLD.u;
	END
	""".trimIndent(),
	"CREATE TRIGGER IF NOT EXISTS project_cleanup AFTER DELETE ON projects BEGIN DELETE FROM history WHERE p=OLD.id;END",

	// Port of server/voice.js. The JS is the source of truth.
	"CREATE TABLE IF NOT EXISTS settings(key TEXT PRIMARY KEY,value TEXT)",
)

// Match the server's retention cutoffs when the database opens.
internal fun pruneLocal(db: Db, now: Long) = db.transaction {
	db.run("DELETE FROM history WHERE created<?", now - 180 * 86400000L)
	db.run("DELETE FROM operations WHERE created<?", now - 90 * 86400000L)
	Unit
}
