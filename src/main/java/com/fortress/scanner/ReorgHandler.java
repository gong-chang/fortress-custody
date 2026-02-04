package com.fortress.scanner;

import com.fortress.domain.entity.AssetTransaction;
import com.fortress.domain.entity.BlockPointer;
import com.fortress.domain.entity.TransactionStatus;
import com.fortress.domain.repository.AssetTransactionRepository;
import com.fortress.domain.repository.BlockPointerRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReorgHandler {

    private static final Logger log = LoggerFactory.getLogger(ReorgHandler.class);

    private final BlockPointerRepository blockPointerRepository;
    private final AssetTransactionRepository assetTransactionRepository;

    public ReorgHandler(BlockPointerRepository blockPointerRepository,
                        AssetTransactionRepository assetTransactionRepository) {
        this.blockPointerRepository = blockPointerRepository;
        this.assetTransactionRepository = assetTransactionRepository;
    }

    @Transactional
    public void handleReorg(long reorgBlockNumber, String newParentHash) {
        log.warn("CRITICAL: Chain reorganization detected at block {}. Rolling back transactions.", reorgBlockNumber);

        int rolledBack = assetTransactionRepository.updateStatusByBlockNumberGreaterThanEqual(
                reorgBlockNumber,
                TransactionStatus.ROLLED_BACK
        );

        log.warn("Marked {} transactions as ROLLED_BACK due to reorg", rolledBack);

        BlockPointer pointer = blockPointerRepository.getSingleton();
        if (pointer != null && pointer.getBlockNumber() >= reorgBlockNumber) {
            pointer.setBlockNumber(reorgBlockNumber - 1);
            pointer.setBlockHash(newParentHash);
            blockPointerRepository.save(pointer);
            log.info("Rewound block pointer to block {} with hash {}", reorgBlockNumber - 1, newParentHash);
        }
    }

    @Transactional
    public void confirmTransactions(long confirmedBlockNumber) {
        var pendingTxs = assetTransactionRepository.findByStatus(TransactionStatus.PENDING);

        int confirmed = 0;
        for (AssetTransaction tx : pendingTxs) {
            if (tx.getBlockNumber() <= confirmedBlockNumber) {
                tx.setStatus(TransactionStatus.CONFIRMED);
                assetTransactionRepository.save(tx);
                confirmed++;
            }
        }

        if (confirmed > 0) {
            log.info("Confirmed {} transactions at block {}", confirmed, confirmedBlockNumber);
        }
    }
}
