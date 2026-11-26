package com.radiko.ui.viewmodel

import com.radiko.library.LibraryRepository
import com.radiko.search.PopularProgram
import com.radiko.search.ProgramSearchRepository
import com.radiko.search.QueryUnderstanding
import com.radiko.search.SearchHit
import com.radiko.search.SearchOutcome
import com.radiko.search.SearchPlan
import com.radiko.search.SearchResults
import com.radiko.station.ALL_AREAS_ID
import com.radiko.station.StationRegistry
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class SearchFilter { All, Past, Upcoming }

data class SearchUiState(
    val query: String = "",
    val loading: Boolean = false,
    val plan: SearchPlan? = null,
    val outcome: SearchOutcome? = null,
    /** 用户点了「仍搜原文」：只用原文的结果。 */
    val originalOnly: Boolean = false,
    val filter: SearchFilter = SearchFilter.All,
    val areaId: String? = null,
    val popular: List<PopularProgram> = emptyList(),
    val popularAreaId: String? = null,
)

/**
 * 节目搜索：输入停下 250ms 才去搜；把 [QueryUnderstanding] 换出来的几种写法一起交给 radiko，结果用 [SearchResults] 整理。
 * 没输入时显示最近搜索和「大家在回听」（radiko 的回听人气排行）。
 */
class SearchViewModel(
    private val repository: ProgramSearchRepository,
    private val library: LibraryRepository,
    dispatcher: CoroutineDispatcher = Dispatchers.Main,
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val _state = MutableStateFlow(SearchUiState())
    val state: StateFlow<SearchUiState> = _state.asStateFlow()
    private var searchJob: Job? = null

    fun onQueryChange(query: String, areaId: String) {
        // 输入法把同一段字再交一次（换焦点、收键盘时常这样）：已经在搜或者搜好了，就不重来。
        if (query == _state.value.query && (searchJob?.isActive == true || _state.value.outcome != null)) return
        _state.update { it.copy(query = query, originalOnly = false) }
        searchJob?.cancel()
        if (query.isBlank()) {
            _state.update { it.copy(loading = false, plan = null, outcome = null) }
            return
        }
        searchJob = scope.launch {
            delay(DEBOUNCE_MILLIS)
            run(query, areaId, originalOnly = false)
        }
    }

    /** 回车、点最近搜索：马上搜，并记进最近搜索。 */
    fun submit(query: String, areaId: String) {
        library.addRecentSearch(query)
        _state.update { it.copy(query = query, originalOnly = false) }
        searchJob?.cancel()
        searchJob = scope.launch { run(query, areaId, originalOnly = false) }
    }

    /** 「仍搜原文」。 */
    fun searchOriginalOnly(areaId: String) {
        val query = _state.value.query
        searchJob?.cancel()
        searchJob = scope.launch { run(query, areaId, originalOnly = true) }
    }

    fun setFilter(filter: SearchFilter) = _state.update { it.copy(filter = filter) }

    fun remember(query: String) = library.addRecentSearch(query)

    private var popularLoadingArea: String? = null

    /** 「大家在回听」：一打开 App 就预先取好（换地区时重取），切到搜索页时直接整块出现，不先出个空标题。 */
    fun loadPopular(areaId: String) {
        val area = areaFor(areaId) ?: "JP13"
        if (_state.value.popularAreaId == area && _state.value.popular.isNotEmpty()) return
        if (popularLoadingArea == area) return
        popularLoadingArea = area
        // 先拿上次存下的显示出来，网络上的到了再换（一样的话就不动，免得重放一遍出现的动画）。
        val cached = repository.cachedPopular(area)
        if (cached.isNotEmpty()) _state.update { it.copy(popular = cached, popularAreaId = area) }
        scope.launch {
            // 界面上最多列 10 档：只留前 12 档，和存下的一样时就不换。
            val fresh = runCatching { repository.popular(area) }.getOrDefault(emptyList()).take(12)
            popularLoadingArea = null
            if (fresh.isEmpty() || fresh == cached) return@launch
            _state.update { it.copy(popular = fresh, popularAreaId = area) }
        }
    }

    /**
     * 节目一律在全国范围里搜（radiko 的 area_id 留空，取前两页）：跨区的节目也能找到；正在浏览的地区另取一页。
     * 本地区的台排在前面（联播的几个台合成一条时，用本地区的那个台）。
     */
    private suspend fun run(query: String, areaId: String, originalOnly: Boolean) {
        val plan = QueryUnderstanding.plan(query) ?: return
        val browsingArea = areaFor(areaId)
        _state.update { it.copy(loading = true, plan = plan, areaId = null) }
        val keys = if (originalOnly) listOf(plan.original) else plan.keys
        val results = keys.map { key ->
            scope.async { key to runCatching { repository.searchWide(key, browsingArea) }.getOrDefault(emptyList<SearchHit>()) }
        }.awaitAll().toMap()
        val usedPlan = if (originalOnly) plan.copy(keys = listOf(plan.original), aliasKey = null, readingKeys = emptySet()) else plan
        val preferred = browsingArea?.let { StationRegistry.getStationsForArea(it).map { station -> station.id }.toSet() }.orEmpty()
        val outcome = SearchResults.combine(usedPlan, results, preferred)
        _state.update { it.copy(loading = false, outcome = outcome, originalOnly = originalOnly) }
    }

    /** 「全国」不限地区（radiko 的 area_id 留空）。 */
    private fun areaFor(areaId: String): String? = areaId.takeIf { it != ALL_AREAS_ID && it.isNotBlank() }

    private companion object {
        const val DEBOUNCE_MILLIS = 250L
    }
}
