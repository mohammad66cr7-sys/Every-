package ir.hamkharj.app.data

import ir.hamkharj.app.domain.FinanceEngine
import ir.hamkharj.app.domain.GroupExpense
import ir.hamkharj.app.domain.PersonalDebtEntry
import ir.hamkharj.app.domain.PersonalEntryKind
import ir.hamkharj.app.domain.Toman
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.util.UUID

/**
 * Local persistence boundary for the personal debt ledger.
 * Group expenses remain a separate ledger and are not mixed into these balances.
 */
class HamKharjRepository(private val dao: HamKharjDao) {

    fun observePersonalLedger(): Flow<List<PersonalDebtEntry>> =
        combine(dao.observeDebts(), dao.observeAllPayments()) { debts, payments ->
            buildList {
                debts.forEach { debt ->
                    add(
                        PersonalDebtEntry(
                            id = debt.id,
                            fromPersonId = debt.debtorId,
                            toPersonId = debt.creditorId,
                            amount = Toman(debt.originalAmount),
                            note = debt.note,
                            kind = PersonalEntryKind.DEBT,
                            createdAtEpochMillis = debt.createdAt,
                            dueDateEpochDay = debt.dueDateEpochDay
                        )
                    )
                }
                payments.forEach { payment ->
                    val debt = debts.firstOrNull { it.id == payment.debtId }
                    if (debt != null) {
                        add(
                            PersonalDebtEntry(
                                id = payment.id,
                                fromPersonId = payment.payerId,
                                toPersonId = debt.creditorId,
                                amount = Toman(payment.amount),
                                note = payment.note,
                                kind = PersonalEntryKind.REPAYMENT,
                                createdAtEpochMillis = payment.paidAt
                            )
                        )
                    }
                }
            }.sortedBy { it.createdAtEpochMillis }
        }

    fun observeGroups(): Flow<List<GroupSummary>> =
        combine(dao.observeGroups(), dao.observeGroupMembers(), dao.observePeople(), dao.observeExpenses(), dao.observeAllShares()) {
                groups, memberships, people, expenses, allShares ->
            groups.map { group ->
                val memberIds = memberships.filter { it.groupId == group.id }.map { it.personId }
                val groupExpenses = expenses.filter { it.groupId == group.id }
                val domainExpenses = groupExpenses.filter { it.status == "APPROVED" }.map { expense ->
                    GroupExpense(
                        id = expense.id,
                        groupId = expense.groupId,
                        title = expense.title,
                        paidByPersonId = expense.paidByPersonId,
                        total = Toman(expense.totalAmount),
                        shares = allShares.filter { it.expenseId == expense.id }
                            .associate { it.personId to Toman(it.shareAmount) },
                        createdAtEpochMillis = expense.createdAt
                    )
                }
                val balances = FinanceEngine.groupNetBalances(domainExpenses)
                GroupSummary(
                    group = group,
                    members = people.filter { it.id in memberIds },
                    expenses = groupExpenses,
                    netBalances = memberIds.associateWith { balances[it] ?: 0L },
                    suggestedSettlements = FinanceEngine.suggestedSettlements(domainExpenses),
                    sharesByExpense = groupExpenses.associate { expense ->
                        expense.id to allShares.filter { it.expenseId == expense.id }
                            .associate { it.personId to it.shareAmount }
                    }
                )
            }
        }

    suspend fun createGroup(name: String, memberNames: List<String>, createdAt: Long) {
        val cleanNames = memberNames.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
        val people = cleanNames.map { PersonEntity(UUID.randomUUID().toString(), it) }
        dao.createGroupSafely(
            ExpenseGroupEntity(UUID.randomUUID().toString(), name.trim(), createdAt),
            people
        )
    }

    suspend fun renameGroup(groupId: String, newName: String) {
        dao.renameGroupSafely(groupId, newName)
    }

    suspend fun addGroupMember(groupId: String, name: String) {
        dao.addGroupMemberSafely(groupId, PersonEntity(UUID.randomUUID().toString(), name.trim()))
    }

    suspend fun removeGroupMember(groupId: String, personId: String) {
        dao.removeGroupMemberSafely(groupId, personId)
    }

    suspend fun deleteGroup(groupId: String) {
        dao.deleteGroupSafely(groupId)
    }

    suspend fun addGroupExpense(
        groupId: String,
        title: String,
        payerId: String,
        total: Long,
        memberIds: List<String>,
        shareAmounts: List<Long>,
        createdAt: Long,
        paymentType: String = "CASH"
    ) {
        require(paymentType == "CASH" || paymentType == "NON_CASH") { "Invalid payment type" }
        require(total > 0L)
        require(memberIds.isNotEmpty()) { "At least one participant is required" }
        require(memberIds.distinct().size == memberIds.size) { "Participants must be unique" }
        require(shareAmounts.size == memberIds.size) { "Enter one share for each member" }
        require(shareAmounts.all { it >= 0L }) { "Shares cannot be negative" }
        require(shareAmounts.fold(0L, Math::addExact) == total) { "Shares must equal expense total" }
        val shares = memberIds.mapIndexed { index, personId ->
            ExpenseShareEntity(UUID.randomUUID().toString(), "pending", personId, shareAmounts[index])
        }
        val expenseId = UUID.randomUUID().toString()
        dao.addGroupExpenseSafely(
            GroupExpenseEntity(expenseId, groupId, title.trim(), total, payerId, createdAt, paymentType, "PENDING", payerId, null),
            shares.map { it.copy(expenseId = expenseId) }
        )
    }

    suspend fun updateGroupExpense(
        expenseId: String,
        groupId: String,
        title: String,
        payerId: String,
        total: Long,
        memberIds: List<String>,
        shareAmounts: List<Long>,
        createdAt: Long,
        paymentType: String = "CASH"
    ) {
        require(paymentType == "CASH" || paymentType == "NON_CASH") { "Invalid payment type" }
        require(expenseId.isNotBlank() && total > 0L)
        require(memberIds.isNotEmpty() && memberIds.distinct().size == memberIds.size)
        require(shareAmounts.size == memberIds.size && shareAmounts.all { it >= 0L })
        require(shareAmounts.fold(0L, Math::addExact) == total)
        val shares = memberIds.mapIndexed { index, personId ->
            ExpenseShareEntity(UUID.randomUUID().toString(), expenseId, personId, shareAmounts[index])
        }
        val existing = dao.findGroupExpense(expenseId)
            ?: throw IllegalArgumentException("Expense not found")
        require(existing.status == "PENDING") { "Only pending expenses can be edited" }
        dao.updateGroupExpenseSafely(
            existing.copy(
                title = title.trim(),
                totalAmount = total,
                paidByPersonId = payerId,
                createdAt = createdAt,
                paymentType = paymentType
            ),
            shares
        )
    }

    suspend fun reviewGroupExpense(expenseId: String, approved: Boolean, reviewerId: String? = null) {
        dao.reviewGroupExpenseSafely(expenseId, if (approved) "APPROVED" else "REJECTED", reviewerId)
    }

    suspend fun deleteGroupExpense(expenseId: String) {
        require(expenseId.isNotBlank())
        dao.deleteGroupExpenseSafely(expenseId)
    }

    suspend fun addDebt(debt: PersonalDebtEntity) {
        dao.addDebtSafely(debt)
    }

    suspend fun repay(debtorId: String, creditorId: String, amount: Long, note: String, paidAt: Long, paymentId: String) {
        dao.repayPairSafely(debtorId, creditorId, amount, paidAt, note, paymentId)
    }

    suspend fun deletePersonalEntry(entryId: String, kind: PersonalEntryKind) {
        require(entryId.isNotBlank())
        if (kind == PersonalEntryKind.DEBT) dao.deletePersonalDebtSafely(entryId)
        else dao.deletePaymentSafely(entryId)
    }

    suspend fun updatePersonalEntry(
        entryId: String,
        kind: PersonalEntryKind,
        amount: Long,
        note: String,
        dueDateEpochDay: Long? = null
    ) {
        require(amount > 0L) { "Amount must be positive" }
        if (kind == PersonalEntryKind.DEBT) {
            val old = dao.findDebt(entryId) ?: throw IllegalArgumentException("Debt not found")
            dao.updatePersonalDebtSafely(old.copy(originalAmount = amount, note = note.trim(), dueDateEpochDay = dueDateEpochDay))
        } else {
            val old = dao.findPayment(entryId) ?: throw IllegalArgumentException("Payment not found")
            dao.updatePaymentSafely(old.copy(amount = amount, note = note.trim()))
        }
    }
}
