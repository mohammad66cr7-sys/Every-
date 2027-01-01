package ir.hamkharj.app.domain

/** Directional personal ledger: fromPerson owes toPerson. */
object FinanceEngine {
 fun recordRepayment(
  existing: List<PersonalDebtEntry>, id: String, debtorId: String, creditorId: String,
  amount: Toman, createdAtEpochMillis: Long, note: String = "",
 ): List<PersonalDebtEntry> {
  require(id.isNotBlank()) { "Entry id is required" }
  require(debtorId.isNotBlank() && creditorId.isNotBlank() && debtorId != creditorId)
  require(amount.value > 0L) { "Repayment must be greater than zero" }
  val outstanding = personalBalances(existing)[debtorId to creditorId] ?: 0L
  require(amount.value <= outstanding) { "Repayment exceeds outstanding debt" }
  return existing + PersonalDebtEntry(id, debtorId, creditorId, amount, note, PersonalEntryKind.REPAYMENT, createdAtEpochMillis)
 }
 fun personalBalances(entries: List<PersonalDebtEntry>): Map<Pair<String, String>, Long> {
  val balances = mutableMapOf<Pair<String, String>, Long>()
  entries.forEach { entry ->
   val key = entry.fromPersonId to entry.toPersonId
   val delta = if (entry.kind == PersonalEntryKind.DEBT) entry.amount.value else -entry.amount.value
   balances[key] = (balances[key] ?: 0L) + delta
  }
  return balances.filterValues { it > 0L }
 }
 /** Positive means the member should receive money from the group. */
 fun groupNetBalances(expenses: List<GroupExpense>): Map<String, Long> {
  val net = mutableMapOf<String, Long>()
  expenses.forEach { expense ->
   net[expense.paidByPersonId] = (net[expense.paidByPersonId] ?: 0L) + expense.total.value
   expense.shares.forEach { (personId, share) -> net[personId] = (net[personId] ?: 0L) - share.value }
  }
  return net
 }
 fun suggestedSettlements(expenses: List<GroupExpense>): List<Settlement> {
  val net = groupNetBalances(expenses)
  val debtors = net.filterValues { it < 0 }.map { it.key to -it.value }.toMutableList()
  val creditors = net.filterValues { it > 0 }.map { it.key to it.value }.toMutableList()
  val result = mutableListOf<Settlement>()
  var d = 0; var c = 0
  while (d < debtors.size && c < creditors.size) {
   val amount = minOf(debtors[d].second, creditors[c].second)
   if (amount > 0) result += Settlement(debtors[d].first, creditors[c].first, Toman(amount))
   debtors[d] = debtors[d].first to (debtors[d].second - amount)
   creditors[c] = creditors[c].first to (creditors[c].second - amount)
   if (debtors[d].second == 0L) d++
   if (creditors[c].second == 0L) c++
  }
  return result
 }
 fun splitEqually(total: Toman, participantIds: List<String>): Map<String, Toman> {
  require(participantIds.isNotEmpty())
  require(participantIds.distinct().size == participantIds.size)
  val base = total.value / participantIds.size
  val remainder = total.value % participantIds.size
  return participantIds.mapIndexed { index, id -> id to Toman(base + if (index < remainder) 1 else 0) }.toMap()
 }
}
