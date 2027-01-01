package ir.hamkharj.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface HamKharjDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun savePerson(person: PersonEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveDebt(debt: PersonalDebtEntity)
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun addPayment(payment: DebtPaymentEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveExpense(expense: GroupExpenseEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveShares(shares: List<ExpenseShareEntity>)

    @Query("SELECT * FROM personal_debts ORDER BY createdAt DESC")
    fun observeDebts(): Flow<List<PersonalDebtEntity>>

    @Query("SELECT * FROM debt_payments WHERE debtId = :debtId")
    suspend fun paymentsForDebt(debtId: String): List<DebtPaymentEntity>

    @Query("SELECT * FROM group_expenses ORDER BY createdAt DESC")
    fun observeExpenses(): Flow<List<GroupExpenseEntity>>

    @Query("SELECT COALESCE(SUM(amount), 0) FROM debt_payments WHERE debtId = :debtId")
    suspend fun paidAmount(debtId: String): Long
}
