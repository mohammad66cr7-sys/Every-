package ir.hamkharj.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface HamKharjDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun savePerson(person: PersonEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertDebt(debt: PersonalDebtEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun addPayment(payment: DebtPaymentEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertGroup(group: ExpenseGroupEntity)

    @Update
    suspend fun updateGroup(group: ExpenseGroupEntity)

    @Query("SELECT * FROM expense_groups WHERE id = :groupId LIMIT 1")
    suspend fun findGroup(groupId: String): ExpenseGroupEntity?

    @Query("SELECT * FROM group_members WHERE groupId = :groupId AND personId = :personId LIMIT 1")
    suspend fun findGroupMember(groupId: String, personId: String): GroupMemberEntity?

    @Query("SELECT COUNT(*) FROM group_members WHERE groupId = :groupId")
    suspend fun countGroupMembers(groupId: String): Int

    @Query("SELECT COUNT(*) FROM group_expenses WHERE groupId = :groupId")
    suspend fun countGroupExpenses(groupId: String): Int

    @Query("SELECT COUNT(*) FROM group_expenses WHERE groupId = :groupId AND paidByPersonId = :personId")
    suspend fun countExpensesPaidByMember(groupId: String, personId: String): Int

    @Query("""
        SELECT COUNT(*) FROM expense_shares s
        INNER JOIN group_expenses e ON e.id = s.expenseId
        WHERE e.groupId = :groupId AND s.personId = :personId
    """)
    suspend fun countMemberShares(groupId: String, personId: String): Int

    @Query("DELETE FROM group_members WHERE groupId = :groupId AND personId = :personId")
    suspend fun deleteGroupMember(groupId: String, personId: String)

    @Query("DELETE FROM expense_shares WHERE expenseId IN (SELECT id FROM group_expenses WHERE groupId = :groupId)")
    suspend fun deleteSharesForGroup(groupId: String)

    @Query("DELETE FROM group_expenses WHERE groupId = :groupId")
    suspend fun deleteExpensesForGroup(groupId: String)

    @Query("DELETE FROM group_members WHERE groupId = :groupId")
    suspend fun deleteMembersForGroup(groupId: String)

    @Query("DELETE FROM expense_groups WHERE id = :groupId")
    suspend fun deleteGroup(groupId: String)

    @Transaction
    suspend fun renameGroupSafely(groupId: String, newName: String) {
        require(newName.isNotBlank()) { "Group name is required" }
        val group = findGroup(groupId) ?: throw IllegalArgumentException("Group not found")
        updateGroup(group.copy(name = newName.trim()))
    }

    @Transaction
    suspend fun addGroupMemberSafely(groupId: String, person: PersonEntity) {
        require(person.displayName.isNotBlank()) { "Member name is required" }
        require(findGroup(groupId) != null) { "Group not found" }
        val existingNames = observeGroupMembersSnapshot(groupId)
            .mapNotNull { findPerson(it)?.displayName?.trim()?.lowercase() }
        require(existingNames.none { it == person.displayName.trim().lowercase() }) {
            "Member already exists"
        }
        savePerson(person)
        insertGroupMembers(listOf(GroupMemberEntity(groupId, person.id)))
    }

    @Transaction
    suspend fun removeGroupMemberSafely(groupId: String, personId: String) {
        require(findGroupMember(groupId, personId) != null) { "Member not found" }
        require(countGroupMembers(groupId) > 2) { "A group must have at least two members" }
        require(countExpensesPaidByMember(groupId, personId) == 0 &&
            countMemberShares(groupId, personId) == 0) {
            "Member has expense history and cannot be removed"
        }
        deleteGroupMember(groupId, personId)
    }

    @Transaction
    suspend fun deleteGroupSafely(groupId: String) {
        require(findGroup(groupId) != null) { "Group not found" }
        deleteSharesForGroup(groupId)
        deleteExpensesForGroup(groupId)
        deleteMembersForGroup(groupId)
        deleteGroup(groupId)
    }

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertGroupMembers(members: List<GroupMemberEntity>)

    @Query("SELECT * FROM expense_groups ORDER BY createdAt DESC")
    fun observeGroups(): Flow<List<ExpenseGroupEntity>>

    @Query("SELECT * FROM group_members")
    fun observeGroupMembers(): Flow<List<GroupMemberEntity>>

    @Query("SELECT * FROM people")
    fun observePeople(): Flow<List<PersonEntity>>

    @Query("SELECT * FROM people WHERE id = :id LIMIT 1")
    suspend fun findPerson(id: String): PersonEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveExpense(expense: GroupExpenseEntity)

    @Update
    suspend fun updateExpense(expense: GroupExpenseEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveShares(shares: List<ExpenseShareEntity>)

    @Query("SELECT * FROM personal_debts ORDER BY createdAt DESC")
    fun observeDebts(): Flow<List<PersonalDebtEntity>>

    @Query("SELECT * FROM debt_payments ORDER BY paidAt DESC")
    fun observeAllPayments(): Flow<List<DebtPaymentEntity>>

    @Query("SELECT * FROM personal_debts WHERE id = :debtId LIMIT 1")
    suspend fun findDebt(debtId: String): PersonalDebtEntity?

    @Query("""
        SELECT d.* FROM personal_debts d
        LEFT JOIN debt_payments p ON p.debtId = d.id
        WHERE d.dueDateEpochDay <= :epochDay
        GROUP BY d.id
        HAVING d.originalAmount > COALESCE(SUM(p.amount), 0)
    """)
    suspend fun findOpenDebtsDueOnOrBefore(epochDay: Long): List<PersonalDebtEntity>

    @Query("SELECT * FROM personal_debts WHERE debtorId = :debtorId AND creditorId = :creditorId ORDER BY createdAt ASC")
    suspend fun debtsForPair(debtorId: String, creditorId: String): List<PersonalDebtEntity>

    @Query("SELECT * FROM debt_payments WHERE debtId = :debtId")
    suspend fun paymentsForDebt(debtId: String): List<DebtPaymentEntity>

    @Query("SELECT COALESCE(SUM(amount), 0) FROM debt_payments WHERE debtId = :debtId")
    suspend fun paidAmount(debtId: String): Long

    @Query("SELECT * FROM group_expenses ORDER BY createdAt DESC")
    fun observeExpenses(): Flow<List<GroupExpenseEntity>>

    @Query("SELECT * FROM expense_shares")
    fun observeAllShares(): Flow<List<ExpenseShareEntity>>

    @Query("DELETE FROM expense_shares WHERE expenseId = :expenseId")
    suspend fun deleteSharesForExpense(expenseId: String)

    @Query("DELETE FROM group_expenses WHERE id = :expenseId")
    suspend fun deleteExpense(expenseId: String)

    @Transaction
    suspend fun deleteGroupExpenseSafely(expenseId: String) {
        deleteSharesForExpense(expenseId)
        deleteExpense(expenseId)
    }

    @Transaction
    suspend fun createGroupSafely(group: ExpenseGroupEntity, people: List<PersonEntity>) {
        require(group.name.isNotBlank()) { "Group name is required" }
        require(people.size >= 2) { "At least two members are required" }
        require(people.map { it.displayName.trim().lowercase() }.distinct().size == people.size) {
            "Member names must be unique"
        }
        people.forEach { require(it.displayName.isNotBlank()) }
        people.forEach { savePerson(it) }
        insertGroup(group)
        insertGroupMembers(people.map { GroupMemberEntity(group.id, it.id) })
    }

    @Transaction
    suspend fun addGroupExpenseSafely(
        expense: GroupExpenseEntity,
        shares: List<ExpenseShareEntity>
    ) {
        require(expense.title.isNotBlank()) { "Expense title is required" }
        require(expense.totalAmount > 0L) { "Expense amount must be positive" }
        require(shares.isNotEmpty()) { "At least one share is required" }
        require(shares.all { it.expenseId == expense.id && it.shareAmount >= 0L })
        require(shares.map { it.personId }.distinct().size == shares.size)
        require(shares.sumOf { it.shareAmount } == expense.totalAmount) {
            "Shares must equal expense total"
        }
        val memberIds = observeGroupMembersSnapshot(expense.groupId)
        require(memberIds.isNotEmpty() && memberIds.contains(expense.paidByPersonId)) {
            "Payer must be a group member"
        }
        require(shares.all { memberIds.contains(it.personId) }) {
            "Every participant must be a group member"
        }
        val recent = findRecentMatchingExpenses(
            expense.groupId, expense.paidByPersonId, expense.totalAmount,
            expense.createdAt - 120_000L, expense.createdAt + 120_000L
        )
        require(recent.none {
            it.title.trim().lowercase() == expense.title.trim().lowercase()
        }) { "Possible duplicate expense" }
        val recent = findRecentMatchingExpenses(
            expense.groupId, expense.paidByPersonId, expense.totalAmount,
            expense.createdAt - 120_000L, expense.createdAt + 120_000L
        )
        require(recent.none {
            it.title.trim().lowercase() == expense.title.trim().lowercase()
        }) { "Possible duplicate expense" }
        saveExpense(expense)
        saveShares(shares)
    }

    @Transaction
    suspend fun updateGroupExpenseSafely(
        expense: GroupExpenseEntity,
        shares: List<ExpenseShareEntity>
    ) {
        require(expense.title.isNotBlank()) { "Expense title is required" }
        require(expense.totalAmount > 0L) { "Expense amount must be positive" }
        require(shares.isNotEmpty()) { "At least one share is required" }
        require(shares.all { it.expenseId == expense.id && it.shareAmount >= 0L })
        require(shares.map { it.personId }.distinct().size == shares.size)
        require(shares.sumOf { it.shareAmount } == expense.totalAmount) {
            "Shares must equal expense total"
        }
        val memberIds = observeGroupMembersSnapshot(expense.groupId)
        require(memberIds.isNotEmpty() && memberIds.contains(expense.paidByPersonId)) {
            "Payer must be a group member"
        }
        require(shares.all { memberIds.contains(it.personId) }) {
            "Every participant must be a group member"
        }
        val existing = findGroupExpense(expense.id)
            ?: throw IllegalArgumentException("Expense not found")
        require(existing.groupId == expense.groupId) { "Group cannot be changed" }
        updateExpense(expense)
        deleteSharesForExpense(expense.id)
        saveShares(shares)
    }

    @Query("SELECT * FROM group_expenses WHERE id = :expenseId LIMIT 1")
    suspend fun findGroupExpense(expenseId: String): GroupExpenseEntity?

    @Query("""
        SELECT * FROM group_expenses
        WHERE groupId = :groupId AND paidByPersonId = :payerId
          AND totalAmount = :amount AND createdAt BETWEEN :fromTime AND :toTime
    """)
    suspend fun findRecentMatchingExpenses(
        groupId: String, payerId: String, amount: Long, fromTime: Long, toTime: Long
    ): List<GroupExpenseEntity>

    @Query("UPDATE group_expenses SET status = :status, reviewedByPersonId = :reviewerId WHERE id = :expenseId")
    suspend fun updateExpenseReview(expenseId: String, status: String, reviewerId: String?)

    @Transaction
    suspend fun reviewGroupExpenseSafely(expenseId: String, status: String, reviewerId: String?) {
        require(status == "APPROVED" || status == "REJECTED") { "Invalid review status" }
        val expense = findGroupExpense(expenseId) ?: throw IllegalArgumentException("Expense not found")
        require(expense.status == "PENDING") { "Only pending expenses can be reviewed" }
        if (reviewerId != null) {
            require(findGroupMember(expense.groupId, reviewerId) != null) { "Reviewer must be a group member" }
        }
        updateExpenseReview(expenseId, status, reviewerId)
    }

    @Query("""
        SELECT * FROM group_expenses
        WHERE groupId = :groupId AND paidByPersonId = :payerId
          AND totalAmount = :amount AND createdAt BETWEEN :fromTime AND :toTime
    """)
    suspend fun findRecentMatchingExpenses(
        groupId: String, payerId: String, amount: Long, fromTime: Long, toTime: Long
    ): List<GroupExpenseEntity>

    @Query("UPDATE group_expenses SET status = :status, reviewedByPersonId = :reviewerId WHERE id = :expenseId")
    suspend fun updateExpenseReview(expenseId: String, status: String, reviewerId: String?)

    @Transaction
    suspend fun reviewGroupExpenseSafely(expenseId: String, status: String, reviewerId: String?) {
        require(status == "APPROVED" || status == "REJECTED") { "Invalid review status" }
        val expense = findGroupExpense(expenseId) ?: throw IllegalArgumentException("Expense not found")
        require(expense.status == "PENDING") { "Only pending expenses can be reviewed" }
        if (reviewerId != null) {
            require(findGroupMember(expense.groupId, reviewerId) != null) { "Reviewer must be a group member" }
        }
        updateExpenseReview(expenseId, status, reviewerId)
    }

    @Query("SELECT personId FROM group_members WHERE groupId = :groupId")
    suspend fun observeGroupMembersSnapshot(groupId: String): List<String>

    @Update
    suspend fun updateDebt(debt: PersonalDebtEntity)

    @Update
    suspend fun updatePayment(payment: DebtPaymentEntity)

    @Query("DELETE FROM debt_payments WHERE debtId = :debtId")
    suspend fun deletePaymentsForDebt(debtId: String)

    @Query("DELETE FROM personal_debts WHERE id = :debtId")
    suspend fun deleteDebt(debtId: String)

    @Query("SELECT COALESCE(SUM(amount), 0) FROM debt_payments WHERE debtId = :debtId AND id != :paymentId")
    suspend fun paidAmountExcluding(debtId: String, paymentId: String): Long

    @Transaction
    suspend fun deletePersonalDebtSafely(debtId: String) {
        require(findDebt(debtId) != null) { "Debt not found" }
        deletePaymentsForDebt(debtId)
        deleteDebt(debtId)
    }

    @Transaction
    suspend fun updatePersonalDebtSafely(updated: PersonalDebtEntity) {
        require(updated.originalAmount > 0L) { "Debt amount must be positive" }
        require(updated.debtorId.isNotBlank() && updated.creditorId.isNotBlank())
        require(updated.debtorId != updated.creditorId) { "Debtor and creditor must differ" }
        val existing = findDebt(updated.id) ?: throw IllegalArgumentException("Debt not found")
        require(existing.debtorId == updated.debtorId && existing.creditorId == updated.creditorId) {
            "Debt parties cannot be changed"
        }
        require(updated.originalAmount >= paidAmount(updated.id)) {
            "Debt amount cannot be less than repayments"
        }
        updateDebt(updated)
    }

    @Transaction
    suspend fun updatePaymentSafely(updated: DebtPaymentEntity) {
        require(updated.amount > 0L) { "Payment must be positive" }
        val debt = findDebt(updated.debtId) ?: throw IllegalArgumentException("Debt not found")
        require(updated.payerId == debt.debtorId) { "Only the debtor can make this repayment" }
        val alreadyPaid = paidAmountExcluding(updated.debtId, updated.id)
        require(updated.amount <= debt.originalAmount - alreadyPaid) {
            "Payment exceeds outstanding debt"
        }
        updatePayment(updated)
    }

    @Transaction
    suspend fun deletePaymentSafely(paymentId: String) {
        val payment = findPayment(paymentId) ?: throw IllegalArgumentException("Payment not found")
        deletePaymentById(paymentId)
    }

    @Query("SELECT * FROM debt_payments WHERE id = :paymentId LIMIT 1")
    suspend fun findPayment(paymentId: String): DebtPaymentEntity?

    @Query("DELETE FROM debt_payments WHERE id = :paymentId")
    suspend fun deletePaymentById(paymentId: String)

    /** The debt and its validation are committed atomically. */
    @Transaction
    suspend fun addDebtSafely(debt: PersonalDebtEntity) {
        require(debt.debtorId.isNotBlank() && debt.creditorId.isNotBlank())
        require(debt.debtorId != debt.creditorId) { "Debtor and creditor must differ" }
        require(debt.originalAmount > 0L) { "Debt amount must be positive" }
        insertDebt(debt)
    }

    /** Allocates a pair-level repayment across oldest open debts atomically. */
    @Transaction
    suspend fun repayPairSafely(
        debtorId: String,
        creditorId: String,
        amount: Long,
        paidAt: Long,
        note: String,
        paymentIdPrefix: String
    ) {
        require(amount > 0L) { "Payment must be positive" }
        val debts = debtsForPair(debtorId, creditorId)
        var remainingToPay = amount
        for (debt in debts) {
            if (remainingToPay == 0L) break
            val outstanding = debt.originalAmount - paidAmount(debt.id)
            if (outstanding <= 0L) continue
            val part = minOf(outstanding, remainingToPay)
            addPayment(DebtPaymentEntity(
                id = paymentIdPrefix + "-" + debt.id,
                debtId = debt.id,
                payerId = debtorId,
                amount = part,
                paidAt = paidAt,
                note = note
            ))
            remainingToPay -= part
        }
        require(remainingToPay == 0L) { "Payment exceeds outstanding debt" }
    }

    /**
     * Only the original debtor may repay the debt. The outstanding balance is
     * checked inside the same transaction to prevent concurrent overpayment.
     */
    @Transaction
    suspend fun addPaymentSafely(payment: DebtPaymentEntity) {
        require(payment.amount > 0L) { "Payment must be positive" }
        val debt = findDebt(payment.debtId)
            ?: throw IllegalArgumentException("Debt not found")
        require(payment.payerId == debt.debtorId) {
            "Only the debtor can make this repayment"
        }
        val remaining = debt.originalAmount - paidAmount(payment.debtId)
        require(payment.amount <= remaining) { "Payment exceeds outstanding debt" }
        addPayment(payment)
    }
}
