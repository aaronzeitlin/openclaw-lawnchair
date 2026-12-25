package app.lawnchair.search.algorithms.engine.provider

import android.content.Context
import app.lawnchair.search.algorithms.engine.SearchProvider
import app.lawnchair.search.algorithms.engine.SearchResult
import com.zeitlinfamily.openclawlauncher.runtime.OpenClawRuntime
import com.zeitlinfamily.openclawlauncher.search.SearchResult as OpenClawSearchResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

object OpenClawSearchProvider : SearchProvider {

    override val id: String = "openclaw"

    override fun search(
        context: Context,
        query: String,
    ): Flow<List<SearchResult>> = flow {
        if (query.isBlank()) {
            emit(emptyList())
            return@flow
        }

        val results = runCatching {
            OpenClawRuntime.getInstance(context)
                .search(query = query, apps = emptyList(), limit = 6)
                .filterNot { it is OpenClawSearchResult.App }
                .map { SearchResult.OpenClaw(data = it) }
        }.getOrDefault(emptyList())

        emit(results)
    }
}
