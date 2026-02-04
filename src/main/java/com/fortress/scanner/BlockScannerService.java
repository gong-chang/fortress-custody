package com.fortress.scanner;

import com.fortress.domain.entity.BlockPointer;
import com.fortress.domain.repository.BlockPointerRepository;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.retry.Retry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.web3j.protocol.Web3j;
import org.web3j.protocol.core.DefaultBlockParameter;
import org.web3j.protocol.core.methods.response.EthBlock;

import java.io.IOException;
import java.math.BigInteger;
import java.util.function.Supplier;

@Service
@ConditionalOnProperty(name = "fortress.scanner.enabled", havingValue = "true", matchIfMissing = true)
public class BlockScannerService {

    private static final Logger log = LoggerFactory.getLogger(BlockScannerService.class);

    private final Web3j web3j;
    private final BlockPointerRepository blockPointerRepository;
    private final BlockProcessingService blockProcessingService;
    private final ReorgHandler reorgHandler;
    private final CircuitBreaker circuitBreaker;
    private final Retry retry;

    @Value("${fortress.scanner.batch-size:10}")
    private int batchSize;

    @Value("${fortress.scanner.confirmations-required:12}")
    private int confirmationsRequired;

    public BlockScannerService(Web3j web3j,
                               BlockPointerRepository blockPointerRepository,
                               BlockProcessingService blockProcessingService,
                               ReorgHandler reorgHandler,
                               CircuitBreaker web3jCircuitBreaker,
                               Retry web3jRetry) {
        this.web3j = web3j;
        this.blockPointerRepository = blockPointerRepository;
        this.blockProcessingService = blockProcessingService;
        this.reorgHandler = reorgHandler;
        this.circuitBreaker = web3jCircuitBreaker;
        this.retry = web3jRetry;
    }

    @Scheduled(fixedDelayString = "${fortress.scanner.poll-interval-ms:12000}")
    public void scanBlocks() {
        try {
            Supplier<Void> decoratedScan = CircuitBreaker.decorateSupplier(circuitBreaker,
                    Retry.decorateSupplier(retry, () -> {
                        performScan();
                        return null;
                    }));
            decoratedScan.get();
        } catch (Exception e) {
            log.error("Block scanning failed: {}", e.getMessage(), e);
        }
    }

    private void performScan() {
        try {
            BigInteger currentHead = web3j.ethBlockNumber().send().getBlockNumber();
            BlockPointer pointer = blockPointerRepository.getSingleton();

            long startBlock;
            String lastBlockHash;

            if (pointer == null) {
                startBlock = currentHead.longValue() - batchSize;
                lastBlockHash = null;
                log.info("No block pointer found. Starting scan from block {}", startBlock);
            } else {
                startBlock = pointer.getBlockNumber() + 1;
                lastBlockHash = pointer.getBlockHash();
            }

            long safeHead = currentHead.longValue() - confirmationsRequired;
            if (startBlock > safeHead) {
                log.debug("Waiting for confirmations. Current: {}, Safe: {}", currentHead, safeHead);
                return;
            }

            long endBlock = Math.min(startBlock + batchSize - 1, safeHead);

            if (lastBlockHash != null) {
                EthBlock firstBlock = web3j.ethGetBlockByNumber(
                        DefaultBlockParameter.valueOf(BigInteger.valueOf(startBlock)),
                        false
                ).send();

                if (firstBlock.getBlock() != null) {
                    String parentHash = firstBlock.getBlock().getParentHash();
                    if (!parentHash.equalsIgnoreCase(lastBlockHash)) {
                        log.warn("Reorg detected! Expected parent hash {} but got {}",
                                lastBlockHash, parentHash);
                        reorgHandler.handleReorg(startBlock, parentHash);
                        return;
                    }
                }
            }

            log.info("Scanning blocks {} to {}", startBlock, endBlock);
            blockProcessingService.processBlockRange(startBlock, endBlock);

            reorgHandler.confirmTransactions(endBlock - confirmationsRequired);

        } catch (IOException e) {
            throw new RuntimeException("Failed to communicate with Ethereum node", e);
        }
    }
}
