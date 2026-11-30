package io.legado.app.help.video

/**
 * 盘上集号 → TMDB 集号 的对齐器。
 *
 * 背景：网盘里的文件名经常用「整季连号」（第二季写第25集）或干脆没有季目录，
 * 而 TMDB 的 episode_number 是「季内编号」（第1集到第24集）。
 * 以前直接拿盘上集号当 TMDB 集号去查表，永远查不到，新集就没标题。
 *
 * 规则（保守优先，宁可少挂也不错挂）：
 * 1) 集号本身在 TMDB 里存在 → 直接用；
 * 2) 剩下的按升序排队「第几个对第几个」，但只有两边数量接近时才做：
 *    - 数量相等：一一对应；
 *    - 盘上多 1~2 集：多出来的按「尾部是新集」处理，取盘上前 n 个对齐；
 *    - 盘上少 1~2 集：取 TMDB 前 n 个对齐；
 *    - 差值超过 2：不做顺序对齐（说明结构不一样，硬对必然错）。
 * 3) 已经分配过的 TMDB 集号不会再分给别的集。
 */
object SeasonEpisodeAligner {

    private const val MAX_COUNT_DIFF = 2

    fun align(diskEpisodes: List<Int>, tmdbEpisodes: List<Int>): Map<Int, Int> {
        val disk = diskEpisodes.filter { it > 0 }.distinct().sorted()
        val tmdb = tmdbEpisodes.filter { it > 0 }.distinct().sorted()
        if (disk.isEmpty() || tmdb.isEmpty()) return emptyMap()

        val tmdbSet = tmdb.toHashSet()
        val result = LinkedHashMap<Int, Int>()
        val used = HashSet<Int>()

        // 1) 精确命中
        disk.forEach { ep ->
            if (ep in tmdbSet) {
                result[ep] = ep
                used.add(ep)
            }
        }

        val leftoverDisk = disk.filter { it !in result.keys }
        val leftoverTmdb = tmdb.filter { it !in used }
        if (leftoverDisk.isEmpty() || leftoverTmdb.isEmpty()) return result

        val diff = leftoverDisk.size - leftoverTmdb.size
        if (diff > MAX_COUNT_DIFF || diff < -MAX_COUNT_DIFF) return result

        val pairs = when {
            diff == 0 -> leftoverDisk.zip(leftoverTmdb)
            diff > 0 -> leftoverDisk.take(leftoverTmdb.size).zip(leftoverTmdb)
            else -> leftoverDisk.zip(leftoverTmdb.take(leftoverDisk.size))
        }
        pairs.forEach { (d, t) ->
            if (!used.contains(t)) {
                result[d] = t
                used.add(t)
            }
        }
        return result
    }
}
