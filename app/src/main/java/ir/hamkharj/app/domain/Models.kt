package ir.hamkharj.app.domain

/** The app stores whole TOMAN values as integers. */
@JvmInline
value class Toman(val value: Long) {
 init { require(value >= 0) { "Amount cannot be negative" } }
}
data class Person(val id: String, val name: String)
enum class PersonalEntryKind { DEBT, REPAYMENT }
data class PersonalDebtEntry(
 val id: String,
 val fromPersonId: String,
 val toPersonId: String,
 val amount: Toman,
 val note: String = "",
 val kind: PersonalEntryKind = PersonalEntryKind.DEBT,
 val createdAtEpochMillis: Long,
 val dueDateEpochDay: Long? = null,
) {
 init {
  require(fromPersonId.isNotBlank() && toPersonId.isNotBlank())
  require(fromPersonId != toPersonId) { "A person cannot owe themselves" }
 }
}
data class GroupExpense(
 val id: String,
 val groupId: String,
 val title: String,
 val paidByPersonId: String,
 val total: Toman,
 val shares: Map<String, Toman>,
 val createdAtEpochMillis: Long,
) {
 init {
  require(shares.isNotEmpty()) { "At least one participant is required" }
  require(shares.values.sumOf { it.value } == total.value) { "Shares must equal total" }
  require(shares.values.all { it.value >= 0 })
 }
}
data class Settlement(val fromPersonId: String, val toPersonId: String, val amount: Toman)
