package app.kinora.core

/*
 * Kinora's cloud data: one JSON document per account (table kinora_users, column data) shared by the website, the Windows app and the
 * Android apps. The merge below is the same rule the website uses, so a title watched on a phone shows up as "continue watching" on
 * the PC and a deletion on one device is not undone by another. Keys the native apps do not know are carried through untouched.
 */

data class UserData(
    val addons: List<String> = emptyList(),
    val lib: Map<String, Map<String, Any?>> = emptyMap(),
    val dlib: Map<String, Long> = emptyMap(),
    val st: Map<String, Any?> = emptyMap(),
    val ew: Map<String, Any?> = emptyMap(),
    val prog: Map<String, Map<String, Any?>> = emptyMap(),
    val dprog: Map<String, Long> = emptyMap(),
    val sub: Map<String, Any?> = emptyMap(),
    val other: Map<String, Any?> = emptyMap(),
) {
    fun toJson(): Map<String, Any?> {
        val m = LinkedHashMap<String, Any?>(other)
        m["addons"] = addons
        m["lib"] = lib
        m["dlib"] = dlib
        m["st"] = st
        m["ew"] = ew
        m["prog"] = prog
        m["dprog"] = dprog
        m["sub"] = sub
        return m
    }

    /** the watch history, newest first, one entry per title, finished films left out (series keep their latest episode) */
    fun continueWatching(limit: Int = 30, finishedAt: Float = 0.95f): List<ProgressEntry> =
        prog.map { (k, v) -> ProgressEntry(k, v) }
            .filter { it.id.isNotEmpty() && it.position > 5 }
            .sortedByDescending { it.at }
            .distinctBy { it.type + "|" + it.id }
            .filter { it.type == "series" || it.fraction < finishedAt }
            .take(limit)

    fun inLibrary(key: String): Boolean = lib.containsKey(key)

    /** adds or removes a library item; a removal leaves a dated marker so other devices do not bring it back */
    fun toggleLibrary(key: String, item: Map<String, Any?>, now: Long): UserData =
        if (lib.containsKey(key)) copy(lib = lib - key, dlib = dlib + (key to now))
        else copy(lib = lib + (key to (item + ("at" to now))), dlib = dlib - key)

    fun withProgress(key: String, entry: Map<String, Any?>, now: Long): UserData =
        copy(prog = prog + (key to (entry + ("at" to now))), dprog = dprog - key)

    fun removeProgress(key: String, now: Long): UserData = copy(prog = prog - key, dprog = dprog + (key to now))

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun fromJson(j: Any?): UserData {
            val o = j.asObj()
            fun mapOfMaps(x: Any?): Map<String, Map<String, Any?>> =
                x.asObj().mapNotNull { (k, v) -> if (v is Map<*, *>) k to (v as Map<String, Any?>) else null }.toMap()
            fun mapOfLongs(x: Any?): Map<String, Long> = x.asObj().mapNotNull { (k, v) -> v.long()?.let { k to it } }.toMap()
            val known = setOf("addons", "lib", "dlib", "st", "ew", "prog", "dprog", "sub")
            return UserData(
                addons = o["addons"].strList(),
                lib = mapOfMaps(o["lib"]),
                dlib = mapOfLongs(o["dlib"]),
                st = o["st"].asObj(),
                ew = o["ew"].asObj(),
                prog = mapOfMaps(o["prog"]),
                dprog = mapOfLongs(o["dprog"]),
                sub = o["sub"].asObj(),
                other = o.filterKeys { it !in known },
            )
        }

        private fun at(m: Map<String, Any?>?): Long = m?.get("at").long() ?: 0L

        /** [local] is what this device has, [cloud] what the account has; the result is what both should keep */
        fun merge(local: UserData, cloud: UserData): UserData {
            val dl = HashMap(local.dlib)
            for ((k, v) in cloud.dlib) dl[k] = maxOf(dl[k] ?: 0L, v)

            val lb = LinkedHashMap(local.lib)
            for ((k, v) in cloud.lib) if (!lb.containsKey(k) && (dl[k] == null || at(v) > dl[k]!!)) lb[k] = v
            lb.entries.removeAll { (k, v) -> dl[k] != null && at(v) <= dl[k]!! }

            val dp = HashMap(local.dprog)
            for ((k, v) in cloud.dprog) dp[k] = maxOf(dp[k] ?: 0L, v)

            val pr = LinkedHashMap(local.prog)
            for ((k, v) in cloud.prog) {
                val mine = pr[k]
                if ((mine == null || at(v) > at(mine)) && at(v) > (dp[k] ?: 0L)) pr[k] = v
            }
            pr.entries.removeAll { (k, v) -> at(v) <= (dp[k] ?: 0L) }

            val addons = LinkedHashSet(local.addons).also { it.addAll(cloud.addons) }.toList()
            return UserData(
                addons = addons,
                lib = lb, dlib = dl,
                st = cloud.st + local.st,        // reactions: this device wins
                ew = cloud.ew + local.ew,        // watched episodes: this device wins
                prog = pr, dprog = dp,
                sub = local.sub + cloud.sub,     // subtitle preferences: the account wins
                other = cloud.other + local.other,
            )
        }
    }
}
