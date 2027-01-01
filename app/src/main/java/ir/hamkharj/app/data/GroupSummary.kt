package ir.hamkharj.app.data

import ir.hamkharj.app.domain.Settlement

data class GroupSummary(
    val group: ExpenseGroupEntity,
    val members: List<PersonEntity>,
    val expenses: List<GroupExpenseEntity>,
    /** Positive = member should receive; negative = member owes. */
    val netBalances: Map<String, Long>,
    val suggestedSettlements: List<Settlement>,
    val sharesByExpense: Map<String, Map<String, Long>> = emptyMap()
)
