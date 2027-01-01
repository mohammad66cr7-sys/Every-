package ir.hamkharj.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface HamKharjDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun savePerson(person: PersonEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertDebt(debt: PersonalDebtEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun addPayment(payment: DebtPaymentEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveExpense(expense: GroupExpenseEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveShares(shares: List<ExpenseShareEntity>)

    @Query("SELECT * FROM personal_debts ORDER BY createdAt DESC")
    fun observeDebts(): Flow<List<PersonalDebtEntity>>

    @Query("SELECT * FROM debt_payments ORDER BY paidAt DESC")
    fun observeAllPayments(): Flow<List<DebtPaymentEntity>>

    @Query("SELECT * FROM personal_debts WHERE id = :debtId LIMIT 1")
    suspend fun findDebt(debtId: String): PersonalDebtEntity?

    @Query("SELECT * FROM debt_payments WHERE debtId = :debtId")
    suspend fun paymentsForDebt(debtId: String): List<DebtPaymentEntity>

    @Query("SELECT COALESCE(SUM(amount), 0) FROM debt_payments WHERE debtId = :debtId")
    suspend fun paidAmount(debtId: String): Long

    @Query("SELECT * FROM group_expenses ORDER BY createdAt DESC")
    fun observeExpenses(): Flow<List<GroupExpenseEntity>>

    /** The debt and its validation are committed atomically. */
    @Transaction
    suspend fun addDebtSafely(debt: PersonalDebtEntity) {
        require(debt.debtorId.isNotBlank() && debt.creditorId.isNotBlank())
        require(debt.debtorId != debt.creditorId) { "Debtor and creditor must differ" }
        require(debt.originalAmount > 0L) { "Debt amount must be positive" }
        insertDebt(debt)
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
