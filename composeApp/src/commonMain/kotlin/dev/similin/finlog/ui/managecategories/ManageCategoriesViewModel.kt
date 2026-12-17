package dev.similin.finlog.ui.managecategories

import dev.similin.finlog.analytics.Actions
import dev.similin.finlog.analytics.Analytics
import dev.similin.finlog.analytics.Events
import dev.similin.finlog.analytics.NoAnalytics
import dev.similin.finlog.analytics.Params
import dev.similin.finlog.analytics.log
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import dev.similin.finlog.data.models.Category
import dev.similin.finlog.data.repo.CategoryRepository

class ManageCategoriesViewModel(
    private val categoryRepository: CategoryRepository,
    private val analytics: Analytics = NoAnalytics
) : ViewModel() {

    data class ManageCategoriesUiState(
        val isLoading: Boolean = true,
        val categories: List<Category> = emptyList()
    )

    var uiState = mutableStateOf(ManageCategoriesUiState())
        private set

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            uiState.value = uiState.value.copy(isLoading = true)
            val categories = categoryRepository.getAll()
            uiState.value = uiState.value.copy(isLoading = false, categories = categories)
        }
    }

    fun delete(id: Long) {
        viewModelScope.launch {
            categoryRepository.delete(id)
            analytics.log(Events.CATEGORY_CHANGED, Params.ACTION to Actions.REMOVED)
            load()
        }
    }
}
