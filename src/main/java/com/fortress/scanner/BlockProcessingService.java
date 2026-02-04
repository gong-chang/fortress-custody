package com.fortress.scanner;

import com.fortress.domain.entity.AssetTransaction;
import com.fortress.domain.entity.BlockPointer;
import com.fortress.domain.entity.CustodyWallet;
import com.fortress.domain.entity.TransactionStatus;
import com.fortress.domain.repository.AssetTransactionRepository;
import com.fortress.domain.repository.BlockPointerRepository;
import com.fortress.domain.repository.CustodyWalletRepository;
import com.fortress.messaging.DepositEvent;
import com.fortress.messaging.DepositEventPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.web3j.protocol.Web3j;
import org.web3j.protocol.core.DefaultBlockParameter;
import org.web3j.protocol.core.methods.request.EthFilter;
import org.web3j.protocol.core.methods.response.EthBlock;
import org.web3j.protocol.core.methods.response.EthLog;
import org.web3j.protocol.core.methods.response.Log;
import org.web3j.protocol.core.methods.response.Transaction;

import java.io.IOException;
import java.math.BigInteger;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * Handles the transactional block processing logic.
 * Separated from BlockScannerService to ensure @Transactional works correctly.
 */
@Service
public class BlockProcessingService {

    private static final Logger log = LoggerFactory.getLogger(BlockProcessingService.class);
    private static final int ETH_DECIMALS = 18;
    private static final String ETH_SYMBOL = "ETH";

    private final Web3j web3j;
    private final BlockPointerRepository blockPointerRepository;
    private final AssetTransactionRepository assetTransactionRepository;
    private final CustodyWalletRepository custodyWalletRepository;
    private final Erc20Decoder erc20Decoder;
    private final DepositEventPublisher depositEventPublisher;

    public BlockProcessingService(Web3j web3j,
                                  BlockPointerRepository blockPointerRepository,
                                  AssetTransactionRepository assetTransactionRepository,
                                  CustodyWalletRepository custodyWalletRepository,
                                  Erc20Decoder erc20Decoder,
                                  DepositEventPublisher depositEventPublisher) {
        this.web3j = web3j;
        this.blockPointerRepository = blockPointerRepository;
        this.assetTransactionRepository = assetTransactionRepository;
        this.custodyWalletRepository = custodyWalletRepository;
        this.erc20Decoder = erc20Decoder;
        this.depositEventPublisher = depositEventPublisher;
    }

    @Transactional
    public void processBlockRange(long startBlock, long endBlock) throws IOException {
        Set<String> watchedAddresses = custodyWalletRepository.findAllAddressesLowerCase();
        if (watchedAddresses.isEmpty()) {
            log.debug("No custody wallets configured. Skipping scan.");
            updateBlockPointer(endBlock);
            return;
        }

        String lastBlockHash = null;

        for (long blockNum = startBlock; blockNum <= endBlock; blockNum++) {
            EthBlock ethBlock = web3j.ethGetBlockByNumber(
                    DefaultBlockParameter.valueOf(BigInteger.valueOf(blockNum)),
                    true
            ).send();

            if (ethBlock.getBlock() == null) {
                log.warn("Block {} not found", blockNum);
                continue;
            }

            EthBlock.Block block = ethBlock.getBlock();
            lastBlockHash = block.getHash();

            processNativeEthTransfers(block, watchedAddresses);
        }

        processErc20Transfers(startBlock, endBlock, watchedAddresses);

        if (lastBlockHash != null) {
            updateBlockPointer(endBlock, lastBlockHash);
        }
    }

    private void processNativeEthTransfers(EthBlock.Block block, Set<String> watchedAddresses) {
        List<EthBlock.TransactionResult> transactions = block.getTransactions();
        if (transactions == null) {
            return;
        }

        for (EthBlock.TransactionResult<?> txResult : transactions) {
            if (txResult.get() instanceof Transaction tx) {
                String toAddress = tx.getTo();
                if (toAddress != null && watchedAddresses.contains(toAddress.toLowerCase())) {
                    BigInteger value = tx.getValue();
                    if (value.compareTo(BigInteger.ZERO) > 0) {
                        saveAndPublishNativeEthTransaction(tx, block.getNumber().longValue());
                    }
                }
            }
        }
    }

    private void saveAndPublishNativeEthTransaction(Transaction tx, long blockNumber) {
        if (assetTransactionRepository.existsByTxHashAndLogIndex(tx.getHash(), 0)) {
            return;
        }

        CustodyWallet wallet = custodyWalletRepository.findByAddressIgnoreCase(tx.getTo())
                .orElse(null);
        if (wallet == null) {
            return;
        }

        AssetTransaction assetTx = new AssetTransaction();
        assetTx.setTxHash(tx.getHash());
        assetTx.setLogIndex(0);
        assetTx.setWallet(wallet);
        assetTx.setTokenAddress(null);
        assetTx.setTokenSymbol(ETH_SYMBOL);
        assetTx.setDecimals(ETH_DECIMALS);
        assetTx.setRawAmount(tx.getValue());
        assetTx.setFromAddress(tx.getFrom());
        assetTx.setBlockNumber(blockNumber);
        assetTx.setStatus(TransactionStatus.PENDING);

        AssetTransaction saved = assetTransactionRepository.save(assetTx);
        log.info("Recorded native ETH deposit: {} wei to {} in tx {}",
                tx.getValue(), tx.getTo(), tx.getHash());

        // Publish deposit event to message queue
        DepositEvent event = DepositEvent.of(
                saved.getId(),
                saved.getTxHash(),
                saved.getLogIndex(),
                wallet.getAddress(),
                wallet.getLabel(),
                null,
                ETH_SYMBOL,
                ETH_DECIMALS,
                saved.getRawAmount(),
                saved.getFromAddress(),
                saved.getBlockNumber()
        );
        depositEventPublisher.publish(event);
    }

    private void processErc20Transfers(long startBlock, long endBlock, Set<String> watchedAddresses)
            throws IOException {
        EthFilter filter = new EthFilter(
                DefaultBlockParameter.valueOf(BigInteger.valueOf(startBlock)),
                DefaultBlockParameter.valueOf(BigInteger.valueOf(endBlock)),
                Collections.emptyList()
        );
        filter.addSingleTopic(Erc20Decoder.TRANSFER_EVENT_SIGNATURE);

        EthLog ethLog = web3j.ethGetLogs(filter).send();
        if (ethLog.hasError()) {
            log.error("Error fetching logs: {}", ethLog.getError().getMessage());
            return;
        }

        for (EthLog.LogResult<?> logResult : ethLog.getLogs()) {
            if (logResult.get() instanceof Log logEntry) {
                try {
                    Erc20Decoder.TransferEvent transfer = erc20Decoder.decode(logEntry);
                    if (watchedAddresses.contains(transfer.to().toLowerCase())) {
                        saveAndPublishErc20Transaction(transfer);
                    }
                } catch (Exception e) {
                    log.debug("Failed to decode log: {}", e.getMessage());
                }
            }
        }
    }

    private void saveAndPublishErc20Transaction(Erc20Decoder.TransferEvent transfer) {
        if (assetTransactionRepository.existsByTxHashAndLogIndex(transfer.txHash(), transfer.logIndex())) {
            return;
        }

        CustodyWallet wallet = custodyWalletRepository.findByAddressIgnoreCase(transfer.to())
                .orElse(null);
        if (wallet == null) {
            return;
        }

        AssetTransaction assetTx = new AssetTransaction();
        assetTx.setTxHash(transfer.txHash());
        assetTx.setLogIndex(transfer.logIndex());
        assetTx.setWallet(wallet);
        assetTx.setTokenAddress(transfer.tokenAddress());
        assetTx.setTokenSymbol("ERC20");
        assetTx.setDecimals(18);
        assetTx.setRawAmount(transfer.amount());
        assetTx.setFromAddress(transfer.from());
        assetTx.setBlockNumber(transfer.blockNumber());
        assetTx.setStatus(TransactionStatus.PENDING);

        AssetTransaction saved = assetTransactionRepository.save(assetTx);
        log.info("Recorded ERC-20 deposit: {} tokens to {} in tx {}",
                transfer.amount(), transfer.to(), transfer.txHash());

        // Publish deposit event to message queue
        DepositEvent event = DepositEvent.of(
                saved.getId(),
                saved.getTxHash(),
                saved.getLogIndex(),
                wallet.getAddress(),
                wallet.getLabel(),
                saved.getTokenAddress(),
                saved.getTokenSymbol(),
                saved.getDecimals(),
                saved.getRawAmount(),
                saved.getFromAddress(),
                saved.getBlockNumber()
        );
        depositEventPublisher.publish(event);
    }

    private void updateBlockPointer(long blockNumber) throws IOException {
        EthBlock ethBlock = web3j.ethGetBlockByNumber(
                DefaultBlockParameter.valueOf(BigInteger.valueOf(blockNumber)),
                false
        ).send();

        if (ethBlock.getBlock() != null) {
            updateBlockPointer(blockNumber, ethBlock.getBlock().getHash());
        }
    }

    private void updateBlockPointer(long blockNumber, String blockHash) {
        BlockPointer pointer = blockPointerRepository.getSingleton();
        if (pointer == null) {
            pointer = new BlockPointer(blockNumber, blockHash);
        } else {
            pointer.setBlockNumber(blockNumber);
            pointer.setBlockHash(blockHash);
        }
        blockPointerRepository.save(pointer);
        log.debug("Updated block pointer to {} ({})", blockNumber, blockHash);
    }
}
