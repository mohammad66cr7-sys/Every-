package ir.hamkharj.app.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "people")
data class PersonEntity(@PrimaryKey val id: String, val displayName: String)

@Entity(tableName = "personal_debts")
data class PersonalDebtEntity(
    @PrimaryKey val id: String,
    val debtorId: String,
    val creditorId: String,
    val originalAmount: Long,
    val createdAt: Long,
    val note: String = "",
    val dueDateEpochDay: Long? = null
)

@Entity(tableName = "debt_payments")
data class DebtPaymentEntity(
    @PrimaryKey val id: String,
    val debtId: String,
    val payerId: String,
    val amount: Long,
    val paidAt: Long,
    val note: String = ""
)

@Entity(tableName = "group_expenses")
data class GroupExpenseEntity(
    @PrimaryKey val id: String,
    val groupId: String,
    val title: String,
    val totalAmount: Long,
    val paidByPersonId: String,
    val createdAt: Long,
    @ColumnInfo(defaultValue = "'CASH'") val paymentType: String = "CASH",
    @ColumnInfo(defaultValue = "'APPROVED'") val status: String = "APPROVED",
    val submittedByPersonId: String? = null,
    val reviewedByPersonId: String? = null
)

@Entity(tableName = "expense_shares")
data class ExpenseShareEntity(
    @PrimaryKey val id: String,
    val expenseId: String,
    val personId: String,
    val shareAmount: Long
)

@Entity(tableName = "expense_groups")
data class ExpenseGroupEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAt: Long
)

@Entity(primaryKeys = ["groupId", "personId"], tableName = "group_members")
data class GroupMemberEntity(
    val groupId: String,
    val personId: String
)
