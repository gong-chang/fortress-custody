package com.fortress.scanner;

import com.fortress.config.RabbitMQConfig;
import com.fortress.domain.entity.AssetTransaction;
import com.fortress.domain.entity.BlockPointer;
import com.fortress.domain.entity.CustodyWallet;
import com.fortress.domain.entity.TransactionStatus;
import com.fortress.domain.repository.AssetTransactionRepository;
import com.fortress.domain.repository.BlockPointerRepository;
import com.fortress.domain.repository.CustodyWalletRepository;
import com.fortress.messaging.DepositEvent;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.web3j.protocol.Web3j;
import org.web3j.protocol.core.DefaultBlockParameter;
import org.web3j.protocol.core.Request;
import org.web3j.protocol.core.methods.response.*;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class BlockScannerServiceIntegrationTest {

    @Autowired
    private BlockScannerService blockScannerService;

    @Autowired
    private CustodyWalletRepository custodyWalletRepository;

    @Autowired
    private AssetTransactionRepository assetTransactionRepository;

    @Autowired
    private BlockPointerRepository blockPointerRepository;

    @Autowired
    private EntityManager entityManager;

    @MockBean
    private Web3j web3j;

    @MockBean
    private RabbitTemplate rabbitTemplate;

    // Test constants
    private static final String CUSTODY_WALLET_ADDRESS = "0x742d35Cc6634C0532925a3b844Bc9e7595f5bB10";
    private static final String EXTERNAL_ADDRESS = "0x1234567890123456789012345678901234567890";
    private static final String TOKEN_CONTRACT_ADDRESS = "0xdAC17F958D2ee523a2206206994597C13D831ec7"; // USDT
    private static final String BLOCK_HASH_100 = "0xabc123def456789000000000000000000000000000000000000000000000100";
    private static final String BLOCK_HASH_101 = "0xabc123def456789000000000000000000000000000000000000000000000101";
    private static final String ETH_TX_HASH = "0x1111111111111111111111111111111111111111111111111111111111111111";
    private static final String ERC20_TX_HASH = "0x2222222222222222222222222222222222222222222222222222222222222222";

    @BeforeEach
    void setUp() {
        // Clean up database
        assetTransactionRepository.deleteAll();
        blockPointerRepository.deleteAll();
        custodyWalletRepository.deleteAll();

        // Reset mocks
        reset(rabbitTemplate);
    }

    @Nested
    @DisplayName("Critical Path: Ingestion -> Filtering -> Persistence -> Messaging")
    class CriticalPathTests {

        @Test
        @DisplayName("Should process Native ETH deposit: ingest, filter, persist, and publish")
        void shouldProcessNativeEthDeposit() throws Exception {
            // Given: A custody wallet exists
            CustodyWallet wallet = createCustodyWallet(CUSTODY_WALLET_ADDRESS, "Test Wallet");

            // Given: Block pointer at block 100
            createBlockPointer(100L, BLOCK_HASH_100);

            // Given: Web3j returns block 101 with ETH transfer to our wallet
            mockBlockNumber(112L); // Current head (101 + 11 confirmations needed, so 112 is safe)
            mockBlockWithEthTransfer(101L, BLOCK_HASH_100, BLOCK_HASH_101,
                    EXTERNAL_ADDRESS, CUSTODY_WALLET_ADDRESS, BigInteger.valueOf(1_000_000_000_000_000_000L)); // 1 ETH
            mockEmptyErc20Logs();

            // When: Scanner runs
            blockScannerService.scanBlocks();

            // Then: AssetTransaction is persisted
            List<AssetTransaction> transactions = assetTransactionRepository.findAll();
            assertThat(transactions).hasSize(1);

            AssetTransaction savedTx = transactions.get(0);
            assertThat(savedTx.getTxHash()).isEqualTo(ETH_TX_HASH);
            assertThat(savedTx.getLogIndex()).isEqualTo(0);
            assertThat(savedTx.getWallet().getAddress()).isEqualToIgnoringCase(CUSTODY_WALLET_ADDRESS);
            assertThat(savedTx.getTokenAddress()).isNull(); // Native ETH
            assertThat(savedTx.getTokenSymbol()).isEqualTo("ETH");
            assertThat(savedTx.getDecimals()).isEqualTo(18);
            assertThat(savedTx.getRawAmount()).isEqualTo(BigInteger.valueOf(1_000_000_000_000_000_000L));
            assertThat(savedTx.getFromAddress()).isEqualTo(EXTERNAL_ADDRESS);
            assertThat(savedTx.getBlockNumber()).isEqualTo(101L);
            assertThat(savedTx.getStatus()).isEqualTo(TransactionStatus.PENDING);

            // Then: DepositEvent is published to RabbitMQ
            ArgumentCaptor<DepositEvent> eventCaptor = ArgumentCaptor.forClass(DepositEvent.class);
            verify(rabbitTemplate).convertAndSend(
                    eq(RabbitMQConfig.EXCHANGE_NAME),
                    eq("fortress.deposit.eth.eth"),
                    eventCaptor.capture()
            );

            DepositEvent publishedEvent = eventCaptor.getValue();
            assertThat(publishedEvent.txHash()).isEqualTo(ETH_TX_HASH);
            assertThat(publishedEvent.walletAddress()).isEqualToIgnoringCase(CUSTODY_WALLET_ADDRESS);
            assertThat(publishedEvent.tokenAddress()).isNull();
            assertThat(publishedEvent.tokenSymbol()).isEqualTo("ETH");
            assertThat(publishedEvent.rawAmount()).isEqualTo(BigInteger.valueOf(1_000_000_000_000_000_000L));

            // Then: Block pointer is updated
            BlockPointer pointer = blockPointerRepository.getSingleton();
            assertThat(pointer.getBlockNumber()).isEqualTo(101L);
            assertThat(pointer.getBlockHash()).isEqualTo(BLOCK_HASH_101);
        }

        @Test
        @DisplayName("Should process ERC-20 deposit: ingest, filter, persist, and publish")
        void shouldProcessErc20Deposit() throws Exception {
            // Given: A custody wallet exists
            CustodyWallet wallet = createCustodyWallet(CUSTODY_WALLET_ADDRESS, "Test Wallet");

            // Given: Block pointer at block 100
            createBlockPointer(100L, BLOCK_HASH_100);

            // Given: Web3j returns block 101 with ERC-20 transfer to our wallet
            mockBlockNumber(112L);
            mockBlockWithNoEthTransfers(101L, BLOCK_HASH_100, BLOCK_HASH_101);
            mockErc20TransferLog(TOKEN_CONTRACT_ADDRESS,
                    EXTERNAL_ADDRESS, CUSTODY_WALLET_ADDRESS, BigInteger.valueOf(1_000_000_000L)); // 1000 USDT (6 decimals)

            // When: Scanner runs
            blockScannerService.scanBlocks();

            // Then: AssetTransaction is persisted
            List<AssetTransaction> transactions = assetTransactionRepository.findAll();
            assertThat(transactions).hasSize(1);

            AssetTransaction savedTx = transactions.get(0);
            assertThat(savedTx.getTxHash()).isEqualTo(ERC20_TX_HASH);
            assertThat(savedTx.getLogIndex()).isEqualTo(5); // From mock
            assertThat(savedTx.getWallet().getAddress()).isEqualToIgnoringCase(CUSTODY_WALLET_ADDRESS);
            assertThat(savedTx.getTokenAddress()).isEqualToIgnoringCase(TOKEN_CONTRACT_ADDRESS);
            assertThat(savedTx.getFromAddress()).isEqualTo(EXTERNAL_ADDRESS);
            assertThat(savedTx.getBlockNumber()).isEqualTo(101L);
            assertThat(savedTx.getStatus()).isEqualTo(TransactionStatus.PENDING);

            // Then: DepositEvent is published to RabbitMQ
            ArgumentCaptor<DepositEvent> eventCaptor = ArgumentCaptor.forClass(DepositEvent.class);
            verify(rabbitTemplate).convertAndSend(
                    eq(RabbitMQConfig.EXCHANGE_NAME),
                    eq("fortress.deposit.erc20.erc20"),
                    eventCaptor.capture()
            );

            DepositEvent publishedEvent = eventCaptor.getValue();
            assertThat(publishedEvent.txHash()).isEqualTo(ERC20_TX_HASH);
            assertThat(publishedEvent.tokenAddress()).isEqualToIgnoringCase(TOKEN_CONTRACT_ADDRESS);
        }

        @Test
        @DisplayName("Should process both Native ETH and ERC-20 in same block")
        void shouldProcessBothEthAndErc20InSameBlock() throws Exception {
            // Given: A custody wallet exists
            CustodyWallet wallet = createCustodyWallet(CUSTODY_WALLET_ADDRESS, "Test Wallet");

            // Given: Block pointer at block 100
            createBlockPointer(100L, BLOCK_HASH_100);

            // Given: Web3j returns block 101 with both ETH and ERC-20 transfers
            mockBlockNumber(112L);
            mockBlockWithEthTransfer(101L, BLOCK_HASH_100, BLOCK_HASH_101,
                    EXTERNAL_ADDRESS, CUSTODY_WALLET_ADDRESS, BigInteger.valueOf(500_000_000_000_000_000L)); // 0.5 ETH
            mockErc20TransferLog(TOKEN_CONTRACT_ADDRESS,
                    EXTERNAL_ADDRESS, CUSTODY_WALLET_ADDRESS, BigInteger.valueOf(2_000_000_000L)); // 2000 USDT

            // When: Scanner runs
            blockScannerService.scanBlocks();

            // Then: Both transactions are persisted
            List<AssetTransaction> transactions = assetTransactionRepository.findAll();
            assertThat(transactions).hasSize(2);

            // Verify ETH transaction
            Optional<AssetTransaction> ethTx = transactions.stream()
                    .filter(tx -> tx.getTokenAddress() == null)
                    .findFirst();
            assertThat(ethTx).isPresent();
            assertThat(ethTx.get().getTokenSymbol()).isEqualTo("ETH");
            assertThat(ethTx.get().getRawAmount()).isEqualTo(BigInteger.valueOf(500_000_000_000_000_000L));

            // Verify ERC-20 transaction
            Optional<AssetTransaction> erc20Tx = transactions.stream()
                    .filter(tx -> tx.getTokenAddress() != null)
                    .findFirst();
            assertThat(erc20Tx).isPresent();
            assertThat(erc20Tx.get().getTokenAddress()).isEqualToIgnoringCase(TOKEN_CONTRACT_ADDRESS);

            // Then: Both events are published
            verify(rabbitTemplate, times(2)).convertAndSend(
                    eq(RabbitMQConfig.EXCHANGE_NAME),
                    anyString(),
                    any(DepositEvent.class)
            );
        }
    }

    @Nested
    @DisplayName("Filtering: Only process transactions for custody wallets")
    class FilteringTests {

        @Test
        @DisplayName("Should ignore ETH transfers to non-custody addresses")
        void shouldIgnoreEthTransfersToNonCustodyAddresses() throws Exception {
            // Given: A custody wallet exists
            createCustodyWallet(CUSTODY_WALLET_ADDRESS, "Test Wallet");
            createBlockPointer(100L, BLOCK_HASH_100);

            // Given: Block contains ETH transfer to a different address
            String otherAddress = "0x9999999999999999999999999999999999999999";
            mockBlockNumber(112L);
            mockBlockWithEthTransfer(101L, BLOCK_HASH_100, BLOCK_HASH_101,
                    EXTERNAL_ADDRESS, otherAddress, BigInteger.valueOf(1_000_000_000_000_000_000L));
            mockEmptyErc20Logs();

            // When: Scanner runs
            blockScannerService.scanBlocks();

            // Then: No transactions are persisted
            List<AssetTransaction> transactions = assetTransactionRepository.findAll();
            assertThat(transactions).isEmpty();

            // Then: No events are published
            verify(rabbitTemplate, never()).convertAndSend(anyString(), anyString(), any(DepositEvent.class));
        }

        @Test
        @DisplayName("Should ignore ERC-20 transfers to non-custody addresses")
        void shouldIgnoreErc20TransfersToNonCustodyAddresses() throws Exception {
            // Given: A custody wallet exists
            createCustodyWallet(CUSTODY_WALLET_ADDRESS, "Test Wallet");
            createBlockPointer(100L, BLOCK_HASH_100);

            // Given: Block contains ERC-20 transfer to a different address
            String otherAddress = "0x9999999999999999999999999999999999999999";
            mockBlockNumber(112L);
            mockBlockWithNoEthTransfers(101L, BLOCK_HASH_100, BLOCK_HASH_101);
            mockErc20TransferLog(TOKEN_CONTRACT_ADDRESS,
                    EXTERNAL_ADDRESS, otherAddress, BigInteger.valueOf(1_000_000_000L));

            // When: Scanner runs
            blockScannerService.scanBlocks();

            // Then: No transactions are persisted
            List<AssetTransaction> transactions = assetTransactionRepository.findAll();
            assertThat(transactions).isEmpty();

            // Then: No events are published
            verify(rabbitTemplate, never()).convertAndSend(anyString(), anyString(), any(DepositEvent.class));
        }

        @Test
        @DisplayName("Should handle case-insensitive address matching")
        void shouldHandleCaseInsensitiveAddressMatching() throws Exception {
            // Given: Custody wallet with checksummed address
            createCustodyWallet(CUSTODY_WALLET_ADDRESS, "Test Wallet");
            createBlockPointer(100L, BLOCK_HASH_100);

            // Given: Block contains transfer to lowercase version of address
            mockBlockNumber(112L);
            mockBlockWithEthTransfer(101L, BLOCK_HASH_100, BLOCK_HASH_101,
                    EXTERNAL_ADDRESS, CUSTODY_WALLET_ADDRESS.toLowerCase(), BigInteger.valueOf(1_000_000_000_000_000_000L));
            mockEmptyErc20Logs();

            // When: Scanner runs
            blockScannerService.scanBlocks();

            // Then: Transaction is persisted (case-insensitive match)
            List<AssetTransaction> transactions = assetTransactionRepository.findAll();
            assertThat(transactions).hasSize(1);
        }
    }

    @Nested
    @DisplayName("Reorg Handling")
    class ReorgHandlingTests {

        @Test
        @DisplayName("Should detect reorg when parent hash doesn't match")
        void shouldDetectReorgWhenParentHashDoesNotMatch() throws Exception {
            // Given: A custody wallet exists
            createCustodyWallet(CUSTODY_WALLET_ADDRESS, "Test Wallet");

            // Given: Block pointer at block 100 with specific hash
            createBlockPointer(100L, BLOCK_HASH_100);

            // Given: We have a transaction from block 101 that should be rolled back
            AssetTransaction existingTx = new AssetTransaction();
            existingTx.setTxHash("0x3333333333333333333333333333333333333333333333333333333333333333");
            existingTx.setLogIndex(0);
            existingTx.setWallet(custodyWalletRepository.findAll().get(0));
            existingTx.setTokenSymbol("ETH");
            existingTx.setDecimals(18);
            existingTx.setRawAmount(BigInteger.valueOf(1_000_000_000_000_000_000L));
            existingTx.setFromAddress(EXTERNAL_ADDRESS);
            existingTx.setBlockNumber(101L);
            existingTx.setStatus(TransactionStatus.PENDING);
            assetTransactionRepository.save(existingTx);

            // Given: Block 101's parent hash doesn't match our stored hash (REORG!)
            String differentParentHash = "0xdifferent000000000000000000000000000000000000000000000000000000";
            mockBlockNumber(112L);
            mockBlockWithDifferentParentHash(101L, differentParentHash, BLOCK_HASH_101);

            // When: Scanner runs
            blockScannerService.scanBlocks();

            // Clear the entity manager cache to see the updated values from @Modifying query
            entityManager.flush();
            entityManager.clear();

            // Then: Existing transaction should be marked as ROLLED_BACK
            List<AssetTransaction> transactions = assetTransactionRepository.findAll();
            assertThat(transactions).hasSize(1);
            assertThat(transactions.get(0).getStatus()).isEqualTo(TransactionStatus.ROLLED_BACK);
        }

        @Test
        @DisplayName("Should continue normally when parent hash matches")
        void shouldContinueNormallyWhenParentHashMatches() throws Exception {
            // Given: A custody wallet exists
            createCustodyWallet(CUSTODY_WALLET_ADDRESS, "Test Wallet");

            // Given: Block pointer at block 100
            createBlockPointer(100L, BLOCK_HASH_100);

            // Given: Block 101's parent hash matches our stored hash (NO REORG)
            mockBlockNumber(112L);
            mockBlockWithEthTransfer(101L, BLOCK_HASH_100, BLOCK_HASH_101,
                    EXTERNAL_ADDRESS, CUSTODY_WALLET_ADDRESS, BigInteger.valueOf(1_000_000_000_000_000_000L));
            mockEmptyErc20Logs();

            // When: Scanner runs
            blockScannerService.scanBlocks();

            // Then: Transaction is processed normally
            List<AssetTransaction> transactions = assetTransactionRepository.findAll();
            assertThat(transactions).hasSize(1);
            assertThat(transactions.get(0).getStatus()).isEqualTo(TransactionStatus.PENDING);
        }
    }

    @Nested
    @DisplayName("Idempotency: Prevent duplicate processing")
    class IdempotencyTests {

        @Test
        @DisplayName("Should not create duplicate transactions for same txHash and logIndex")
        void shouldNotCreateDuplicateTransactions() throws Exception {
            // Given: A custody wallet exists
            createCustodyWallet(CUSTODY_WALLET_ADDRESS, "Test Wallet");
            createBlockPointer(100L, BLOCK_HASH_100);

            // Given: Transaction already exists in database
            AssetTransaction existingTx = new AssetTransaction();
            existingTx.setTxHash(ETH_TX_HASH);
            existingTx.setLogIndex(0);
            existingTx.setWallet(custodyWalletRepository.findAll().get(0));
            existingTx.setTokenSymbol("ETH");
            existingTx.setDecimals(18);
            existingTx.setRawAmount(BigInteger.valueOf(1_000_000_000_000_000_000L));
            existingTx.setFromAddress(EXTERNAL_ADDRESS);
            existingTx.setBlockNumber(101L);
            existingTx.setStatus(TransactionStatus.PENDING);
            assetTransactionRepository.save(existingTx);

            // Given: Same block is scanned again
            mockBlockNumber(112L);
            mockBlockWithEthTransfer(101L, BLOCK_HASH_100, BLOCK_HASH_101,
                    EXTERNAL_ADDRESS, CUSTODY_WALLET_ADDRESS, BigInteger.valueOf(1_000_000_000_000_000_000L));
            mockEmptyErc20Logs();

            // When: Scanner runs
            blockScannerService.scanBlocks();

            // Then: Still only one transaction exists
            List<AssetTransaction> transactions = assetTransactionRepository.findAll();
            assertThat(transactions).hasSize(1);

            // Then: No new events are published (duplicate detection)
            verify(rabbitTemplate, never()).convertAndSend(anyString(), anyString(), any(DepositEvent.class));
        }
    }

    // ==================== Helper Methods ====================

    private CustodyWallet createCustodyWallet(String address, String label) {
        CustodyWallet wallet = new CustodyWallet();
        wallet.setAddress(address);
        wallet.setLabel(label);
        return custodyWalletRepository.save(wallet);
    }

    private void createBlockPointer(long blockNumber, String blockHash) {
        BlockPointer pointer = new BlockPointer(blockNumber, blockHash);
        blockPointerRepository.save(pointer);
    }

    private void mockBlockNumber(long blockNumber) throws Exception {
        EthBlockNumber ethBlockNumber = mock(EthBlockNumber.class);
        when(ethBlockNumber.getBlockNumber()).thenReturn(BigInteger.valueOf(blockNumber));

        Request mockRequest = mock(Request.class);
        when(mockRequest.send()).thenReturn(ethBlockNumber);
        doReturn(mockRequest).when(web3j).ethBlockNumber();
    }

    private void mockBlockWithEthTransfer(long blockNumber, String parentHash, String blockHash,
                                          String from, String to, BigInteger value) throws Exception {
        // Create transaction
        Transaction tx = mock(Transaction.class);
        when(tx.getHash()).thenReturn(ETH_TX_HASH);
        when(tx.getFrom()).thenReturn(from);
        when(tx.getTo()).thenReturn(to);
        when(tx.getValue()).thenReturn(value);

        // Create block
        EthBlock.Block block = mock(EthBlock.Block.class);
        when(block.getNumber()).thenReturn(BigInteger.valueOf(blockNumber));
        when(block.getHash()).thenReturn(blockHash);
        when(block.getParentHash()).thenReturn(parentHash);

        EthBlock.TransactionResult txResult = mock(EthBlock.TransactionResult.class);
        when(txResult.get()).thenReturn(tx);

        List<EthBlock.TransactionResult> transactions = new ArrayList<>();
        transactions.add(txResult);
        when(block.getTransactions()).thenReturn(transactions);

        EthBlock ethBlock = mock(EthBlock.class);
        when(ethBlock.getBlock()).thenReturn(block);

        Request mockRequest = mock(Request.class);
        when(mockRequest.send()).thenReturn(ethBlock);
        doReturn(mockRequest).when(web3j).ethGetBlockByNumber(any(DefaultBlockParameter.class), anyBoolean());
    }

    private void mockBlockWithNoEthTransfers(long blockNumber, String parentHash, String blockHash) throws Exception {
        EthBlock.Block block = mock(EthBlock.Block.class);
        when(block.getNumber()).thenReturn(BigInteger.valueOf(blockNumber));
        when(block.getHash()).thenReturn(blockHash);
        when(block.getParentHash()).thenReturn(parentHash);
        when(block.getTransactions()).thenReturn(Collections.emptyList());

        EthBlock ethBlock = mock(EthBlock.class);
        when(ethBlock.getBlock()).thenReturn(block);

        Request mockRequest = mock(Request.class);
        when(mockRequest.send()).thenReturn(ethBlock);
        doReturn(mockRequest).when(web3j).ethGetBlockByNumber(any(DefaultBlockParameter.class), anyBoolean());
    }

    private void mockBlockWithDifferentParentHash(long blockNumber, String parentHash, String blockHash) throws Exception {
        EthBlock.Block block = mock(EthBlock.Block.class);
        when(block.getNumber()).thenReturn(BigInteger.valueOf(blockNumber));
        when(block.getHash()).thenReturn(blockHash);
        when(block.getParentHash()).thenReturn(parentHash);
        when(block.getTransactions()).thenReturn(Collections.emptyList());

        EthBlock ethBlock = mock(EthBlock.class);
        when(ethBlock.getBlock()).thenReturn(block);

        Request mockRequest = mock(Request.class);
        when(mockRequest.send()).thenReturn(ethBlock);
        doReturn(mockRequest).when(web3j).ethGetBlockByNumber(any(DefaultBlockParameter.class), anyBoolean());
    }

    private void mockErc20TransferLog(String tokenAddress, String from, String to, BigInteger amount) throws Exception {
        // ERC-20 Transfer event topics
        String transferTopic = Erc20Decoder.TRANSFER_EVENT_SIGNATURE;
        String fromTopic = "0x000000000000000000000000" + from.substring(2);
        String toTopic = "0x000000000000000000000000" + to.substring(2);

        // Amount as hex data
        String amountHex = "0x" + String.format("%064x", amount);

        Log log = mock(Log.class);
        when(log.getTransactionHash()).thenReturn(ERC20_TX_HASH);
        when(log.getLogIndex()).thenReturn(BigInteger.valueOf(5));
        when(log.getAddress()).thenReturn(tokenAddress);
        when(log.getBlockNumber()).thenReturn(BigInteger.valueOf(101L));
        when(log.getTopics()).thenReturn(List.of(transferTopic, fromTopic, toTopic));
        when(log.getData()).thenReturn(amountHex);

        EthLog.LogResult logResult = mock(EthLog.LogResult.class);
        when(logResult.get()).thenReturn(log);

        List<EthLog.LogResult> logs = new ArrayList<>();
        logs.add(logResult);

        EthLog ethLog = mock(EthLog.class);
        when(ethLog.getLogs()).thenReturn(logs);
        when(ethLog.hasError()).thenReturn(false);

        Request mockRequest = mock(Request.class);
        when(mockRequest.send()).thenReturn(ethLog);
        doReturn(mockRequest).when(web3j).ethGetLogs(any());
    }

    private void mockEmptyErc20Logs() throws Exception {
        EthLog ethLog = mock(EthLog.class);
        when(ethLog.getLogs()).thenReturn(Collections.emptyList());
        when(ethLog.hasError()).thenReturn(false);

        Request mockRequest = mock(Request.class);
        when(mockRequest.send()).thenReturn(ethLog);
        doReturn(mockRequest).when(web3j).ethGetLogs(any());
    }
}
