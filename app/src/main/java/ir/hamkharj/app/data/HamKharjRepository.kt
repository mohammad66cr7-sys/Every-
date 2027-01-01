package ir.hamkharj.app.data

import ir.hamkharj.app.domain.PersonalDebtEntry
import ir.hamkharj.app.domain.PersonalEntryKind
import ir.hamkharj.app.domain.Toman
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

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
                            createdAtEpochMillis = debt.createdAt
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

    suspend fun addDebt(debt: PersonalDebtEntity) {
        dao.addDebtSafely(debt)
    }

    suspend fun repay(debtorId: String, creditorId: String, amount: Long, note: String, paidAt: Long, paymentId: String) {
        dao.repayPairSafely(debtorId, creditorId, amount, paidAt, note, paymentId)
    }
}
