package com.fortress.settlement;

import com.fortress.domain.entity.CustodyWallet;
import com.fortress.domain.repository.CustodyWalletRepository;
import com.fortress.settlement.GasStationService.GasFees;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.retry.Retry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.web3j.crypto.RawTransaction;
import org.web3j.protocol.Web3j;
import org.web3j.protocol.core.DefaultBlockParameterName;
import org.web3j.protocol.core.methods.response.EthSendTransaction;

import java.io.IOException;
import java.math.BigInteger;
import java.util.List;
import java.util.function.Supplier;

@Service
@ConditionalOnProperty(name = "fortress.sweeper.enabled", havingValue = "true", matchIfMissing = true)
public class SweeperService {

    private static final Logger log = LoggerFactory.getLogger(SweeperService.class);

    private final Web3j web3j;
    private final CustodyWalletRepository custodyWalletRepository;
    private final GasStationService gasStationService;
    private final NonceManager nonceManager;
    private final TransactionBuilder transactionBuilder;
    private final CircuitBreaker circuitBreaker;
    private final Retry retry;

    @Value("${fortress.sweeper.treasury-address}")
    private String treasuryAddress;

    @Value("${fortress.sweeper.min-sweep-threshold-wei:100000000000000000}")
    private BigInteger minSweepThreshold;

    public SweeperService(Web3j web3j,
                          CustodyWalletRepository custodyWalletRepository,
                          GasStationService gasStationService,
                          NonceManager nonceManager,
                          TransactionBuilder transactionBuilder,
                          CircuitBreaker web3jCircuitBreaker,
                          Retry web3jRetry) {
        this.web3j = web3j;
        this.custodyWalletRepository = custodyWalletRepository;
        this.gasStationService = gasStationService;
        this.nonceManager = nonceManager;
        this.transactionBuilder = transactionBuilder;
        this.circuitBreaker = web3jCircuitBreaker;
        this.retry = web3jRetry;
    }

    @Scheduled(cron = "${fortress.sweeper.cron:0 0 * * * *}")
    public void sweepWallets() {
        log.info("Starting scheduled wallet sweep");

        try {
            Supplier<Void> decoratedSweep = CircuitBreaker.decorateSupplier(circuitBreaker,
                    Retry.decorateSupplier(retry, () -> {
                        performSweep();
                        return null;
                    }));
            decoratedSweep.get();
        } catch (Exception e) {
            log.error("Wallet sweep failed: {}", e.getMessage(), e);
        }
    }

    private void performSweep() {
        List<CustodyWallet> wallets = custodyWalletRepository.findAll();

        if (wallets.isEmpty()) {
            log.debug("No custody wallets configured. Skipping sweep.");
            return;
        }

        int swept = 0;
        int skipped = 0;

        for (CustodyWallet wallet : wallets) {
            try {
                if (sweepWallet(wallet)) {
                    swept++;
                } else {
                    skipped++;
                }
            } catch (Exception e) {
                log.error("Failed to sweep wallet {}: {}", wallet.getAddress(), e.getMessage());
            }
        }

        log.info("Sweep complete. Swept: {}, Skipped: {}", swept, skipped);
    }

    private boolean sweepWallet(CustodyWallet wallet) throws IOException {
        String address = wallet.getAddress();

        BigInteger balance = web3j.ethGetBalance(address, DefaultBlockParameterName.LATEST)
                .send()
                .getBalance();

        GasFees gasFees = gasStationService.calculateFees();
        BigInteger gasCost = gasFees.maxFeePerGas().multiply(gasFees.gasLimit());
        BigInteger minRequired = gasCost.multiply(BigInteger.valueOf(3));

        if (balance.compareTo(minRequired) <= 0) {
            log.debug("Wallet {} balance {} below threshold {}", address, balance, minRequired);
            return false;
        }

        if (balance.compareTo(minSweepThreshold) < 0) {
            log.debug("Wallet {} balance {} below minimum sweep threshold {}", address, balance, minSweepThreshold);
            return false;
        }

        BigInteger sweepAmount = balance.subtract(gasCost);

        log.info("Sweeping {} wei from {} to treasury", sweepAmount, address);

        long nonce = nonceManager.getNextNonce(address);

        RawTransaction rawTx = transactionBuilder.buildEip1559Transaction(
                nonce,
                gasFees,
                treasuryAddress,
                sweepAmount
        );

        byte[] signedTx = transactionBuilder.signTransaction(rawTx);
        String signedTxHex = transactionBuilder.encodeToHex(signedTx);

        EthSendTransaction response = web3j.ethSendRawTransaction(signedTxHex).send();

        if (response.hasError()) {
            log.error("Failed to broadcast sweep tx from {}: {}",
                    address, response.getError().getMessage());
            return false;
        }

        String txHash = response.getTransactionHash();
        log.info("Sweep transaction broadcast: {} from {} ({} wei)", txHash, address, sweepAmount);

        return true;
    }

    public void sweepWalletManually(String walletAddress) throws IOException {
        CustodyWallet wallet = custodyWalletRepository.findByAddressIgnoreCase(walletAddress)
                .orElseThrow(() -> new IllegalArgumentException("Wallet not found: " + walletAddress));

        boolean swept = sweepWallet(wallet);
        if (!swept) {
            log.info("Wallet {} not swept - balance below threshold", walletAddress);
        }
    }
}
