package com.fortress.settlement;

import com.fortress.domain.entity.NonceTracker;
import com.fortress.domain.repository.NonceTrackerRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.web3j.protocol.Web3j;
import org.web3j.protocol.core.DefaultBlockParameterName;

import java.io.IOException;
import java.math.BigInteger;

@Service
public class NonceManager {

    private static final Logger log = LoggerFactory.getLogger(NonceManager.class);

    private final NonceTrackerRepository nonceTrackerRepository;
    private final Web3j web3j;

    public NonceManager(NonceTrackerRepository nonceTrackerRepository, Web3j web3j) {
        this.nonceTrackerRepository = nonceTrackerRepository;
        this.web3j = web3j;
    }

    @Transactional
    public long getNextNonce(String address) {
        String normalizedAddress = address.toLowerCase();

        NonceTracker tracker = nonceTrackerRepository.findByAddressForUpdate(normalizedAddress)
                .orElseGet(() -> initializeFromChain(normalizedAddress));

        long nonce = tracker.getCurrentNonce();
        tracker.setCurrentNonce(nonce + 1);
        nonceTrackerRepository.save(tracker);

        log.debug("Allocated nonce {} for address {}", nonce, address);
        return nonce;
    }

    private NonceTracker initializeFromChain(String address) {
        try {
            BigInteger chainNonce = web3j.ethGetTransactionCount(
                    address,
                    DefaultBlockParameterName.PENDING
            ).send().getTransactionCount();

            NonceTracker tracker = new NonceTracker(address, chainNonce.longValue());
            nonceTrackerRepository.save(tracker);

            log.info("Initialized nonce tracker for {} with nonce {}", address, chainNonce);
            return tracker;
        } catch (IOException e) {
            throw new RuntimeException("Failed to fetch nonce from chain for " + address, e);
        }
    }

    @Transactional
    public void resetNonce(String address) {
        String normalizedAddress = address.toLowerCase();
        nonceTrackerRepository.deleteById(normalizedAddress);
        log.info("Reset nonce tracker for {}", address);
    }

    @Transactional
    public void syncNonceFromChain(String address) {
        String normalizedAddress = address.toLowerCase();
        nonceTrackerRepository.deleteById(normalizedAddress);
        initializeFromChain(normalizedAddress);
    }
}
