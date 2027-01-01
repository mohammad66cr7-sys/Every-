package ir.hamkharj.app.data

data class GroupSummary(
    val group: ExpenseGroupEntity,
    val members: List<PersonEntity>,
    val expenses: List<GroupExpenseEntity>
)
