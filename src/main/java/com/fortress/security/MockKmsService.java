package com.fortress.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.web3j.crypto.Credentials;
import org.web3j.crypto.Keys;
import org.web3j.crypto.Sign;
import org.web3j.crypto.Sign.SignatureData;

@Service
public class MockKmsService implements KmsService {

    private static final Logger log = LoggerFactory.getLogger(MockKmsService.class);

    private final Credentials credentials;
    private final String address;

    public MockKmsService() {
        // WARNING: This is a mock implementation for development only.
        // In production, use a real HSM/KMS integration.
        // This private key is for testing purposes only - never use in production.
        String mockPrivateKey = "0x" + "a".repeat(64);
        this.credentials = Credentials.create(mockPrivateKey);
        this.address = Keys.toChecksumAddress(credentials.getAddress());
        log.warn("MockKmsService initialized with test address: {}. DO NOT USE IN PRODUCTION.", address);
    }

    @Override
    public SignatureData sign(byte[] dataHash) {
        if (dataHash == null || dataHash.length != 32) {
            throw new IllegalArgumentException("Data hash must be exactly 32 bytes");
        }
        return Sign.signMessage(dataHash, credentials.getEcKeyPair(), false);
    }

    @Override
    public String getAddress() {
        return address;
    }
}
