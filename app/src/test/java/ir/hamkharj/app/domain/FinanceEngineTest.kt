package ir.hamkharj.app.domain
import org.junit.Assert.assertEquals
import org.junit.Test
class FinanceEngineTest {
 @Test fun personalDebtIsDirectionalAndSeparate() {
  val rows = listOf(
   PersonalDebtEntry("1","me","friend",Toman(2_000_000),createdAtEpochMillis=1),
   PersonalDebtEntry("2","me","friend",Toman(500_000),note="repayment",kind=PersonalEntryKind.REPAYMENT,createdAtEpochMillis=2)
  )
  assertEquals(1_500_000L, FinanceEngine.personalBalances(rows)["me" to "friend"])
 }
 @Test fun repaymentCannotExceedOutstandingDebt() {
  val debt = PersonalDebtEntry("d1","me","friend",Toman(2_000),createdAtEpochMillis=1)
  val after = FinanceEngine.recordRepayment(listOf(debt),"r1","me","friend",Toman(500),2)
  assertEquals(1_500L, FinanceEngine.personalBalances(after)["me" to "friend"])
  try {
   FinanceEngine.recordRepayment(after,"r2","me","friend",Toman(1_501),3)
   throw AssertionError("Overpayment should be rejected")
  } catch (_: IllegalArgumentException) { }
 }
 @Test fun equalSplitPreservesExactTotal() {
  val shares = FinanceEngine.splitEqually(Toman(100),listOf("a","b","c"))
  assertEquals(100L,shares.values.sumOf { it.value })
  assertEquals(34L,shares["a"]?.value)
 }
 @Test fun groupExpenseNetsPayerAndShares() {
  val expense = GroupExpense("e","g","taxi","a",Toman(900),mapOf("a" to Toman(300),"b" to Toman(300),"c" to Toman(300)),1)
  assertEquals(600L,FinanceEngine.groupNetBalances(listOf(expense))["a"])
  assertEquals(-300L,FinanceEngine.groupNetBalances(listOf(expense))["b"])
 }
}
