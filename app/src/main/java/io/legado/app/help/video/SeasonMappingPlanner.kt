package io.legado.app.help.video

/**
 * TMDB 侧一季的元信息，来自 /tv/{id} 的 seasons 数组。
 * 只保留正片季（seasonNumber > 0），特别篇在规划器里过滤。
 */
data class TmdbSeasonInfo(
    val seasonNumber: Int,
    val episodeCount: Int,
    val airDate: String? = null
)

/** 盘上一集。season 来自目录名/文件名解析，解析不出时调用方按 1 传入。 */
data class DiskEpisode(val season: Int, val episode: Int)

/**
 * 盘上集号 → TMDB 季集的映射结果。
 *
 * 设计原则：只映射「能确定」的集，宁可不映射也不猜着错位。
 * 错一位的后果是把整部剧的标题串到别的集上，比留空更难发现。
 */
data class SeasonPlan(
    val mapping: Map<DiskEpisode, Pair<Int, Int>> = emptyMap(),
    val branch: Branch = Branch.NONE,
    val targetSeasons: List<Int> = emptyList(),
    val risks: List<String> = emptyList()
) {
    enum class Branch { FORCED, TAGGED, MULTI_DIR, EXACT, SMALLEST_FIT, GLOBAL, NONE }

    val branchLabel: String
        get() = when (branch) {
            Branch.FORCED -> "人工锁定"
            Branch.TAGGED -> "目录季号"
            Branch.MULTI_DIR -> "多季目录"
            Branch.EXACT -> "集数相等"
            Branch.SMALLEST_FIT -> "最小可容纳"
            Branch.GLOBAL -> "全局展开"
            Branch.NONE -> "无匹配"
        }
}

object SeasonMappingPlanner {

    private const val SPECIAL_SEASON = 0

    /**
     * 决策优先级：
     * 1) 人工指定过季 → 整部剧都按那一季走，集号直配（尊重用户的手动选择）；
     * 2) 盘上解析出多个季 → 逐季独立映射，各找各季；
     * 3) 盘上只有一季：
     *    a. 有某季集数与盘上集数恰好相等 → 直配（集数并列取季号最大的那季）；
     *    b. 有季能装下盘上集数 → 取最小的那季，按偏移顺序对齐；
     *    c. 加起来够 → 把正片季按季号升序展开成全局连续序号；
     *    d. 都不行 → 不映射。
     */
    fun plan(
        disk: List<DiskEpisode>,
        tmdbSeasons: List<TmdbSeasonInfo>,
        forcedSeason: Int = 0
    ): SeasonPlan {
        val seasons = tmdbSeasons
            .filter { it.seasonNumber > SPECIAL_SEASON && it.episodeCount > 0 }
            .distinctBy { it.seasonNumber }
            .sortedBy { it.seasonNumber }

        val episodes = disk.filter { it.episode > 0 }.distinct()
        if (episodes.isEmpty()) {
            return SeasonPlan(branch = SeasonPlan.Branch.NONE, risks = listOf("盘上没有可用集号"))
        }
        if (seasons.isEmpty()) {
            return SeasonPlan(branch = SeasonPlan.Branch.NONE, risks = listOf("TMDB 没有正片季"))
        }

        // 1. 人工锁定
        if (forcedSeason > 0) {
            val target = seasons.firstOrNull { it.seasonNumber == forcedSeason }
            val risks = mutableListOf<String>()
            if (target == null) {
                risks += "人工指定第 $forcedSeason 季不在 TMDB 季清单里"
            } else {
                val over = episodes.count { it.episode > target.episodeCount }
                if (over > 0) risks += "$over 集超出第 $forcedSeason 季集数 ${target.episodeCount}"
            }
            return SeasonPlan(
                mapping = episodes.associateWith { forcedSeason to it.episode },
                branch = SeasonPlan.Branch.FORCED,
                targetSeasons = listOf(forcedSeason),
                risks = risks
            )
        }

        // 2. 盘上本身就是多季目录
        val diskSeasonNumbers = episodes.map { it.season }.distinct().sorted()
        if (diskSeasonNumbers.size > 1) {
            val mapping = mutableMapOf<DiskEpisode, Pair<Int, Int>>()
            val risks = mutableListOf<String>()
            episodes.forEach { e ->
                val target = seasons.firstOrNull { it.seasonNumber == e.season }
                when {
                    target == null -> risks += "盘上第 ${e.season} 季在 TMDB 季清单里不存在"
                    e.episode > target.episodeCount ->
                        risks += "第 ${e.season} 季第 ${e.episode} 集超出 TMDB 集数 ${target.episodeCount}"
                    else -> mapping[e] = e.season to e.episode
                }
            }
            return SeasonPlan(
                mapping = mapping,
                branch = SeasonPlan.Branch.MULTI_DIR,
                targetSeasons = diskSeasonNumbers.filter { n -> seasons.any { it.seasonNumber == n } },
                risks = risks.distinct()
            )
        }

        // 3. 盘上单季
        val diskSeason = episodes.first().season
        val eps = episodes.map { it.episode }.distinct().sorted()
        val count = eps.size
        val first = eps.first()
        val last = eps.last()
        val contiguous = (last - first + 1) == count
        val risks = mutableListOf<String>()
        if (!contiguous) risks += "盘上集号不连续（$first..$last，共 $count 集）"

        // 目录/文件名已经写明是第几季（第二季、S03）：先认这个季号。
        // 不能拿"集数相等"去猜——26 集的第三季和 26 集的第四季集数一样，猜必错。
        if (diskSeason > 1) {
            val tagged = seasons.firstOrNull { it.seasonNumber == diskSeason }
            if (tagged == null) {
                risks += "TMDB 季清单里没有第 $diskSeason 季"
                return SeasonPlan(emptyMap(), SeasonPlan.Branch.NONE, emptyList(), risks)
            }
            if (first != 1 && contiguous) {
                risks += "盘上从第 $first 集起，按偏移映射到第 $diskSeason 季"
            }
            if (count > tagged.episodeCount) {
                risks += "盘上 $count 集多于第 $diskSeason 季的 ${tagged.episodeCount} 集"
            }
            val mapping = eps.mapNotNull { ep ->
                val tmdbEp = offsetOf(ep, first, contiguous, count) ?: return@mapNotNull null
                if (tmdbEp > tagged.episodeCount) return@mapNotNull null
                DiskEpisode(diskSeason, ep) to (tagged.seasonNumber to tmdbEp)
            }.toMap()
            return SeasonPlan(mapping, SeasonPlan.Branch.TAGGED, listOf(diskSeason), risks)
        }

        // a. 集数恰好相等。
        // 并列时优先「季号和盘上季号一致」的那季：熊出没第一季、果宝特攻第一季这类
        // 每季都是 52 集的片子，单纯取季号最大的会稳定串到最后一季。
        // 但盘上集号超出该季集数时不认它（27..52 这种整季连号明显是第二季的内容）。
        val exactCandidates = seasons.filter { it.episodeCount == count }
        val exact = exactCandidates.firstOrNull { it.seasonNumber == diskSeason && last <= it.episodeCount }
            ?: exactCandidates.maxByOrNull { it.seasonNumber }
        if (exact != null) {
            if (exactCandidates.size > 1) {
                risks += if (exact.seasonNumber == diskSeason) {
                    "有 ${exactCandidates.size} 季集数都是 $count，按盘上季号取第 ${exact.seasonNumber} 季"
                } else {
                    "有 ${exactCandidates.size} 季集数都是 $count，取季号最大的第 ${exact.seasonNumber} 季"
                }
            }
            if (first != 1 && contiguous) {
                risks += "盘上从第 $first 集起，按偏移映射到第 ${exact.seasonNumber} 季第 1 集起"
            }
            val mapping = eps.mapNotNull { ep ->
                val tmdbEp = offsetOf(ep, first, contiguous, count) ?: return@mapNotNull null
                if (tmdbEp > exact.episodeCount) return@mapNotNull null
                DiskEpisode(diskSeason, ep) to (exact.seasonNumber to tmdbEp)
            }.toMap()
            return SeasonPlan(mapping, SeasonPlan.Branch.EXACT, listOf(exact.seasonNumber), risks)
        }

        // b. 能装下的最小季
        val fit = seasons.filter { it.episodeCount >= count }.minByOrNull { it.episodeCount }
        if (fit != null) {
            if (first != 1 && contiguous) {
                risks += "盘上从第 $first 集起，按偏移映射到第 ${fit.seasonNumber} 季"
            }
            val mapping = eps.mapNotNull { ep ->
                val tmdbEp = offsetOf(ep, first, contiguous, count) ?: return@mapNotNull null
                if (tmdbEp > fit.episodeCount) return@mapNotNull null
                DiskEpisode(diskSeason, ep) to (fit.seasonNumber to tmdbEp)
            }.toMap()
            val dropped = count - mapping.size
            if (dropped > 0) {
                risks += "$dropped 集超出第 ${fit.seasonNumber} 季集数 ${fit.episodeCount}，未映射"
            }
            return SeasonPlan(mapping, SeasonPlan.Branch.SMALLEST_FIT, listOf(fit.seasonNumber), risks)
        }

        // c. 所有季加起来才够：展开成全局连续序号
        val total = seasons.sumOf { it.episodeCount }
        if (contiguous && total >= count) {
            val flat = ArrayList<Pair<Int, Int>>(total)
            seasons.forEach { s ->
                for (i in 1..s.episodeCount) flat += s.seasonNumber to i
            }
            val mapping = eps.mapNotNull { ep ->
                // 全局序号直接用盘上集号：整季连号的第 27 集就是全剧第 27 集
                if (ep < 1 || ep > flat.size) return@mapNotNull null
                DiskEpisode(diskSeason, ep) to flat[ep - 1]
            }.toMap()
            return SeasonPlan(mapping, SeasonPlan.Branch.GLOBAL, seasons.map { it.seasonNumber }, risks)
        }

        risks += "TMDB 所有季合计 $total 集，盘上 $count 集，无法确定对应关系"
        return SeasonPlan(emptyMap(), SeasonPlan.Branch.NONE, emptyList(), risks)
    }

    /**
     * 盘上集号 → 目标季内的集号。
     * 连续时按起点偏移；不连续时不做偏移（偏移必错位），只保留原集号由调用方判断是否越界。
     */
    private fun offsetOf(episode: Int, first: Int, contiguous: Boolean, count: Int): Int? {
        if (episode <= 0) return null
        // 只有一集时不偏移：盘上孤零零一个 120.mp4，偏移会把它算成第 1 集、串上第 1 集的标题
        if (!contiguous || count <= 1) return episode
        return episode - first + 1
    }
}
