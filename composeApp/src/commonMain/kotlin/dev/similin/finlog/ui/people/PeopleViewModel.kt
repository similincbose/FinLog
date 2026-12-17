package dev.similin.finlog.ui.people

import dev.similin.finlog.analytics.Actions
import dev.similin.finlog.analytics.Analytics
import dev.similin.finlog.analytics.Events
import dev.similin.finlog.analytics.NoAnalytics
import dev.similin.finlog.analytics.Params
import dev.similin.finlog.analytics.Sources
import dev.similin.finlog.analytics.log
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.similin.finlog.data.models.Balance
import dev.similin.finlog.data.models.Money
import dev.similin.finlog.data.models.Person
import dev.similin.finlog.data.models.Settlement
import dev.similin.finlog.data.repo.PeopleRepository
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlin.time.Clock

class PeopleViewModel(
    private val peopleRepository: PeopleRepository,
    private val analytics: Analytics = NoAnalytics
) : ViewModel() {

    /** A person and what is unsettled with them, one balance per currency. */
    data class PersonBalances(val person: Person, val balances: List<Balance>)

    data class PeopleUiState(
        val isLoading: Boolean = true,
        val people: List<PersonBalances> = emptyList(),
        val settlements: List<Settlement> = emptyList(),
        val message: String? = null
    )

    var uiState = mutableStateOf(PeopleUiState())
        private set

    /** Called by the screen each time it is shown. */
    fun load() {
        viewModelScope.launch {
            val balances = peopleRepository.getBalances().groupBy { it.person.id }
            val people = peopleRepository.getAll().map { PersonBalances(it, balances[it.id].orEmpty()) }
            val settlements = peopleRepository.getSettlements()
            uiState.value = uiState.value.copy(isLoading = false, people = people, settlements = settlements)
        }
    }

    /** Adds a person, or renames [id]. Returns why it can't be done, or null. */
    suspend fun saveName(id: Long?, name: String): String? {
        val error = peopleRepository.saveName(id, name)
        if (error == null) {
            analytics.log(Events.PERSON_CHANGED, Params.ACTION to if (id == null) Actions.ADDED else Actions.EDITED)
            load()
        }
        return error
    }

    fun delete(person: Person) {
        viewModelScope.launch {
            if (!peopleRepository.delete(person.id)) {
                uiState.value = uiState.value.copy(
                    message = "${person.name} is part of split expenses or settlements, so they can't be removed"
                )
            } else {
                analytics.log(Events.PERSON_CHANGED, Params.ACTION to Actions.REMOVED)
            }
            load()
        }
    }

    /** Records [paid] changing hands, in whichever direction [balance] calls for. */
    fun settle(balance: Balance, paid: Money) {
        viewModelScope.launch {
            val received = if (balance.amount.isNegative) Money(-paid.minorUnits, paid.currencyCode) else paid
            peopleRepository.settle(balance.person.id, received, Clock.System.todayIn(TimeZone.currentSystemDefault()))
            analytics.log(Events.SPLIT_SETTLED, Params.SOURCE to Sources.BALANCES)
            load()
        }
    }

    fun undo(settlement: Settlement) {
        viewModelScope.launch {
            peopleRepository.deleteSettlement(settlement.id)
            analytics.log(Events.SETTLEMENT_UNDONE, Params.SOURCE to Sources.BALANCES)
            load()
        }
    }

    fun consumeMessage() {
        uiState.value = uiState.value.copy(message = null)
    }
}
