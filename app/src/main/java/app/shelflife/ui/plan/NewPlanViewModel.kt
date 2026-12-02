package app.shelflife.ui.plan

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.shelflife.data.gemini.GeminiException
import app.shelflife.data.gemini.PlanRequest
import app.shelflife.data.plan.DayPlan
import app.shelflife.data.plan.DayTargets
import app.shelflife.data.plan.PlanDao
import app.shelflife.data.plan.PlanRepository
import app.shelflife.data.plan.ShoppingList
import app.shelflife.data.plan.withSnack
import app.shelflife.data.settings.SettingsRepository
import app.shelflife.ui.container
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate

enum class NewPlanPhase { Setup, Generating, Review }

/** Set up a plan, let Gemini draft it, review/swap, then save (replacing the current plan). */
class NewPlanViewModel(
    private val plans: PlanRepository,
    private val planDao: PlanDao,
    settings: SettingsRepository,
) : ViewModel() {
    var loaded by mutableStateOf(false)
        private set
    var phase by mutableStateOf(NewPlanPhase.Setup)
        private set
    var start by mutableStateOf(LocalDate.now())
        private set
    var days by mutableStateOf(4)
        private set
    var cookDates by mutableStateOf(emptySet<LocalDate>())
        private set
    var groceryTrip by mutableStateOf<LocalDate?>(null)
    var notes by mutableStateOf("")
    var hasCurrentPlan by mutableStateOf(false)
        private set
    var targets by mutableStateOf<DayTargets?>(null)
        private set

    var draft by mutableStateOf<List<DayPlan>>(emptyList())
        private set
    var swapping by mutableStateOf<LocalDate?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private var cookingWeekdays: Set<DayOfWeek> = DayOfWeek.entries.toSet()
    private var groceryWeekday: DayOfWeek? = null

    val dates: List<LocalDate> get() = (0 until days).map { start.plusDays(it.toLong()) }
    private val request get() = PlanRequest(dates, cookDates.filter { it in dates }.toSet(), groceryTrip, notes)
    val shopping get() = ShoppingList.build(draft)

    init {
        viewModelScope.launch {
            val s = settings.settings.first()
            cookingWeekdays = s.cookingDays
            groceryWeekday = s.groceryDay
            days = s.planDays.coerceIn(1, MAX_DAYS)
            hasCurrentPlan = planDao.observeCurrent().first() != null
            targets = plans.dayTargets()
            resetDayChoices()
            loaded = true
        }
    }

    /** Prefills cooking days and the trip from the usual weekdays in Settings. */
    private fun resetDayChoices() {
        cookDates = dates.filter { it.dayOfWeek in cookingWeekdays }.toSet()
        groceryTrip = dates.firstOrNull { it.dayOfWeek == groceryWeekday }
    }

    fun changeStart(date: LocalDate) {
        start = date
        resetDayChoices()
    }

    fun changeDays(n: Int) {
        days = n.coerceIn(1, MAX_DAYS)
        resetDayChoices()
    }

    fun toggleCook(date: LocalDate) {
        cookDates = if (date in cookDates) cookDates - date else cookDates + date
    }

    fun generate() {
        phase = NewPlanPhase.Generating
        error = null
        viewModelScope.launch {
            try {
                draft = plans.generate(request)
                phase = NewPlanPhase.Review
            } catch (e: GeminiException) {
                error = e.message
                phase = if (draft.isEmpty()) NewPlanPhase.Setup else NewPlanPhase.Review
            }
        }
    }

    fun backToSetup() {
        phase = NewPlanPhase.Setup
    }

    fun swap(date: LocalDate, hint: String) {
        if (swapping != null) return
        swapping = date
        viewModelScope.launch {
            try {
                draft = plans.swap(request, draft, date, hint)
            } catch (e: GeminiException) {
                error = e.message
            } finally {
                swapping = null
            }
        }
    }

    var rebalancing by mutableStateOf<LocalDate?>(null)
        private set

    fun rebalance(date: LocalDate) {
        if (rebalancing != null || swapping != null) return
        rebalancing = date
        viewModelScope.launch {
            try {
                draft = plans.rebalance(request, draft, date)
            } catch (e: GeminiException) {
                error = e.message
            } finally {
                rebalancing = null
            }
        }
    }

    /** Sets (or removes, when null) a snack's amount; it stays as the user set it. */
    fun editSnack(date: LocalDate, index: Int, quantity: Double?) {
        draft = draft.map { if (it.date == date) it.withSnack(index, quantity) else it }
    }

    /** Sets the catalog food of a dinner ingredient or snack, recalculating its numbers. */
    fun changeFood(date: LocalDate, snack: Boolean, index: Int, ref: String) = viewModelScope.launch {
        draft = draft.map { if (it.date == date) plans.withFood(it, snack, index, ref) else it }
    }

    fun save(onDone: () -> Unit) = viewModelScope.launch {
        plans.save(request, draft)
        onDone()
    }

    fun dismissError() {
        error = null
    }

    companion object {
        const val MAX_DAYS = 7

        val Factory = viewModelFactory {
            initializer { NewPlanViewModel(container.plans, container.planDao, container.settings) }
        }
    }
}
