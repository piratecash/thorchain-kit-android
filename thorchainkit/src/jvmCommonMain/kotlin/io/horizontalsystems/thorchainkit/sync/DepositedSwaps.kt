package io.horizontalsystems.thorchainkit.sync

import io.horizontalsystems.thorchainkit.database.TransactionSyncerStorage
import io.horizontalsystems.thorchainkit.models.CoinTransfer
import io.horizontalsystems.thorchainkit.models.Transaction
import io.horizontalsystems.thorchainkit.network.SenderFee
import io.horizontalsystems.thorchainkit.network.ThornodeApiProvider
import io.horizontalsystems.thorchainkit.network.TxDetails
import kotlinx.coroutines.CancellationException

/**
 * The affiliate fee of a swap is itself swapped under the same tx hash, from the same address. Midgard
 * before 2.35.1 may keep that fee swap as the only action of the tx: the wallet's own deposit replaces it.
 */
internal class DepositedSwaps(
    private val address: String,
    private val thornodeApiProvider: ThornodeApiProvider,
    private val storage: TransactionSyncerStorage
) {
    private val checkedHashes = mutableSetOf<String>()

    suspend fun restore(transactions: List<Transaction>): List<Transaction> {
        var nodeAvailable = true

        return transactions.map { transaction ->
            if (!transaction.mayBeFeeSwap()) return@map transaction

            val stored = storage.getTransaction(transaction.hash)
            when {
                stored != null && !stored.mayBeFeeSwap() ->
                    transaction.copy(incoming = stored.incoming, memo = stored.memo)
                !nodeAvailable || transaction.hash in checkedHashes -> transaction
                else -> fromNode(transaction) ?: transaction.also { nodeAvailable = false }
            }
        }
    }

    // null when the node did not answer: the action is stored as is and checked again on a later pass
    private suspend fun fromNode(transaction: Transaction): Transaction? =
        try {
            val deposit = thornodeApiProvider.fetchTransactionDetails(transaction.hash)?.let(::deposit)
            checkedHashes.add(transaction.hash)
            deposit?.let { (memo, coins) -> transaction.copy(incoming = coins, memo = memo) } ?: transaction
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            null
        }

    private fun deposit(tx: TxDetails): Pair<String, List<CoinTransfer>>? {
        val message = tx.tx?.body?.messages?.singleOrNull { it.type?.endsWith(SenderFee.MSG_DEPOSIT) == true }
            ?: return null
        val coins = message.coins.orEmpty().map { coin ->
            CoinTransfer(address, coin.asset ?: return null, ThornodeApiProvider.parseAmount(coin.amount, "deposit"))
        }
        return message.memo?.let { it to coins }?.takeIf { coins.isNotEmpty() }
    }

    private fun Transaction.mayBeFeeSwap(): Boolean =
        type == SWAP && incoming.any { it.address == address } && memo?.matches(zeroAffiliateFeeMemo) == true

    private companion object {
        const val SWAP = "swap"

        // SWAP:ASSET:DESTINATION:LIMIT:AFFILIATE:0 — a fee swap pays no affiliate fee of its own
        val zeroAffiliateFeeMemo = Regex("(=|s|swap)(:[^:]*){3}:[^:]+:0", RegexOption.IGNORE_CASE)
    }
}
