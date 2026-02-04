package com.fortress.scanner;

import org.springframework.stereotype.Component;
import org.web3j.protocol.core.methods.response.Log;

import java.math.BigInteger;

@Component
public class Erc20Decoder {

    public static final String TRANSFER_EVENT_SIGNATURE =
            "0xddf252ad1be2c89b69c2b068fc378daa952ba7f163c4a11628f55a4df523b3ef";

    public boolean isTransferEvent(Log log) {
        if (log.getTopics() == null || log.getTopics().isEmpty()) {
            return false;
        }
        return TRANSFER_EVENT_SIGNATURE.equalsIgnoreCase(log.getTopics().get(0));
    }

    public TransferEvent decode(Log log) {
        if (!isTransferEvent(log)) {
            throw new IllegalArgumentException("Log is not a Transfer event");
        }

        if (log.getTopics().size() < 3) {
            throw new IllegalArgumentException("Invalid Transfer event: insufficient topics");
        }

        String from = extractAddress(log.getTopics().get(1));
        String to = extractAddress(log.getTopics().get(2));
        BigInteger amount = extractAmount(log.getData());

        return new TransferEvent(
                from,
                to,
                amount,
                log.getAddress(),
                log.getTransactionHash(),
                log.getLogIndex().intValue(),
                log.getBlockNumber().longValue()
        );
    }

    private String extractAddress(String topic) {
        if (topic == null || topic.length() < 42) {
            throw new IllegalArgumentException("Invalid topic for address extraction");
        }
        String addressHex = topic.substring(topic.length() - 40);
        return "0x" + addressHex;
    }

    private BigInteger extractAmount(String data) {
        if (data == null || data.length() < 3) {
            return BigInteger.ZERO;
        }
        String hex = data.startsWith("0x") ? data.substring(2) : data;
        if (hex.isEmpty()) {
            return BigInteger.ZERO;
        }
        return new BigInteger(hex, 16);
    }

    public record TransferEvent(
            String from,
            String to,
            BigInteger amount,
            String tokenAddress,
            String txHash,
            int logIndex,
            long blockNumber
    ) {
    }
}
