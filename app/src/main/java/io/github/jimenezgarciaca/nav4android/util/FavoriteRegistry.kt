package io.github.jimenezgarciaca.nav4android.util

object FavoriteRegistry {
    enum class Kind { SONG, ALBUM, ARTIST }

    // One request's decision and the one before it. A refusal strikes its own record and, skipping
    // records already struck, the unaccepted records beneath it that carry the same decision, since
    // those are earlier attempts at the same decision. Any other failed request is withdrawn alone
    // unless the retry queue takes over its decision, and a decision handed to that queue strikes
    // the pending records above the newest accepted one that say the opposite. Resolve reads past
    // struck records. A record the server accepted is never struck, and accepting one lifts a strike
    // it took while its request was still open.
    class Record internal constructor(
        internal val key: String,
        internal val starred: Boolean,
        internal val previous: Record?,
    ) {
        internal var accepted = false
        internal var struck = false
    }

    private val records = HashMap<String, Record>()

    // Set by the session callback so the notification heart follows a song star made anywhere in
    // the app. It runs on the caller's thread while the lock is held, so it must only post work.
    @JvmField
    @Volatile
    var onChange: Runnable? = null

    @JvmStatic
    @Synchronized
    fun set(kind: Kind, id: String?, isStarred: Boolean): Record? {
        if (id == null) return null
        val key = key(kind, id)
        val record = Record(key, isStarred, records[key])
        records[key] = record
        changed()
        return record
    }

    @JvmStatic
    @Synchronized
    fun resolve(kind: Kind, id: String?, serverSaysStarred: Boolean): Boolean {
        val live = if (id != null) surviving(records[key(kind, id)]) else null
        return live?.starred ?: serverSaysStarred
    }

    @JvmStatic
    @Synchronized
    fun isCurrent(record: Record?): Boolean =
        record != null && surviving(records[record.key]) === record

    @JvmStatic
    @Synchronized
    fun accept(record: Record?) {
        if (record == null) return
        record.accepted = true
        record.struck = false
        changed()
    }

    @JvmStatic
    @Synchronized
    fun strike(record: Record?) {
        if (record == null) return
        var r: Record? = record
        while (r != null) {
            if (!r.struck) {
                if (r.accepted || r.starred != record.starred) break
                r.struck = true
            }
            r = r.previous
        }
        changed()
    }

    @JvmStatic
    @Synchronized
    fun withdraw(record: Record?) {
        if (record == null || record.accepted) return
        record.struck = true
        changed()
    }

    @JvmStatic
    @Synchronized
    fun supersede(kind: Kind, id: String?, isStarred: Boolean) {
        if (id == null) return
        var r = records[key(kind, id)]
        while (r != null && !r.accepted) {
            if (r.starred != isStarred) r.struck = true
            r = r.previous
        }
        changed()
    }

    @JvmStatic
    @Synchronized
    fun clear() {
        records.clear()
        changed()
    }

    private fun changed() {
        onChange?.run()
    }

    private fun surviving(record: Record?): Record? {
        var r = record
        while (r != null && r.struck) r = r.previous
        return r
    }

    private fun key(kind: Kind, id: String): String = kind.name + ":" + id
}
