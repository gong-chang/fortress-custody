package com.fortress.messaging;

import java.math.BigInteger;
import java.time.Instant;
import java.util.UUID;

public record DepositEvent(
        UUID transactionId,
        String txHash,
        Integer logIndex,
        String walletAddress,
        String walletLabel,
        String tokenAddress,
        String tokenSymbol,
        Integer decimals,
        BigInteger rawAmount,
        String fromAddress,
        Long blockNumber,
        Instant detectedAt
) {
    public static DepositEvent of(UUID transactionId,
                                   String txHash,
                                   Integer logIndex,
                                   String walletAddress,
                                   String walletLabel,
                                   String tokenAddress,
                                   String tokenSymbol,
                                   Integer decimals,
                                   BigInteger rawAmount,
                                   String fromAddress,
                                   Long blockNumber) {
        return new DepositEvent(
                transactionId,
                txHash,
                logIndex,
                walletAddress,
                walletLabel,
                tokenAddress,
                tokenSymbol,
                decimals,
                rawAmount,
                fromAddress,
                blockNumber,
                Instant.now()
        );
    }
}
