package ir.hamkharj.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class FinanceEngineTest {
    @Test
    fun reciprocalDebtsAreNettedIntoOneBalance() {
        val rows = listOf(
            PersonalDebtEntry("1", "me", "friend", Toman(2_000_000), createdAtEpochMillis = 1),
            PersonalDebtEntry("2", "friend", "me", Toman(500_000), createdAtEpochMillis = 2)
        )
        assertEquals(mapOf(("me" to "friend") to 1_500_000L), FinanceEngine.personalBalances(rows))
    }

    @Test
    fun repaymentReducesTheOutstandingDebt() {
        val debt = PersonalDebtEntry("1", "me", "friend", Toman(2_000_000), createdAtEpochMillis = 1)
        val after = FinanceEngine.recordRepayment(listOf(debt), "2", "me", "friend", Toman(500_000), 2)
        assertEquals(1_500_000L, FinanceEngine.personalBalances(after)["me" to "friend"])
    }

    @Test
    fun repaymentCannotExceedOutstandingDebt() {
        val debt = PersonalDebtEntry("1", "me", "friend", Toman(2_000), createdAtEpochMillis = 1)
        assertThrows(IllegalArgumentException::class.java) {
            FinanceEngine.recordRepayment(listOf(debt), "2", "me", "friend", Toman(2_001), 2)
        }
    }

    @Test
    fun equalSplitPreservesExactTotalAndRemainder() {
        val shares = FinanceEngine.splitEqually(Toman(100), listOf("a", "b", "c"))
        assertEquals(100L, shares.values.sumOf { it.value })
        assertEquals(listOf(34L, 33L, 33L), shares.values.map { it.value })
    }

    @Test
    fun suggestedSettlementsMatchGroupNetBalances() {
        val expense = GroupExpense(
            "e1", "g1", "dinner", "a", Toman(1_200),
            mapOf("a" to Toman(400), "b" to Toman(400), "c" to Toman(400)), 1
        )
        assertEquals(
            listOf(Settlement("b", "a", Toman(400)), Settlement("c", "a", Toman(400))),
            FinanceEngine.suggestedSettlements(listOf(expense))
        )
    }

    @Test
    fun groupBalancesIncludeMembersWithNoExpenseShareAsZero() {
        val expense = GroupExpense(
            "e1", "g1", "taxi", "a", Toman(600),
            mapOf("a" to Toman(300), "b" to Toman(300)), 1
        )
        val net = FinanceEngine.groupNetBalances(listOf(expense))
        assertEquals(300L, net["a"])
        assertEquals(-300L, net["b"])
        assertEquals(null, net["c"])
    }

    @Test
    fun groupExpenseNetsPayerAndShares() {
        val expense = GroupExpense(
            "e", "g", "taxi", "a", Toman(900),
            mapOf("a" to Toman(300), "b" to Toman(300), "c" to Toman(300)), 1
        )
        val net = FinanceEngine.groupNetBalances(listOf(expense))
        assertEquals(600L, net["a"])
        assertEquals(-300L, net["b"])
        assertEquals(-300L, net["c"])
    }
}
