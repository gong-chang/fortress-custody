package com.fortress.settlement;

import org.springframework.stereotype.Service;
import org.web3j.protocol.Web3j;
import org.web3j.protocol.core.DefaultBlockParameterName;
import org.web3j.utils.Convert;

import java.io.IOException;
import java.math.BigInteger;

@Service
public class GasStationService {

    private static final BigInteger DEFAULT_PRIORITY_FEE = Convert.toWei("2", Convert.Unit.GWEI).toBigInteger();
    private static final BigInteger GAS_LIMIT_ETH_TRANSFER = BigInteger.valueOf(21000);

    private final Web3j web3j;

    public GasStationService(Web3j web3j) {
        this.web3j = web3j;
    }

    public GasFees calculateFees() throws IOException {
        var block = web3j.ethGetBlockByNumber(DefaultBlockParameterName.LATEST, false).send();

        if (block.getBlock() == null) {
            throw new IOException("Failed to fetch latest block");
        }

        BigInteger baseFee = block.getBlock().getBaseFeePerGas();
        if (baseFee == null) {
            baseFee = Convert.toWei("30", Convert.Unit.GWEI).toBigInteger();
        }

        BigInteger maxPriorityFee = DEFAULT_PRIORITY_FEE;
        BigInteger maxFeePerGas = baseFee.multiply(BigInteger.TWO).add(maxPriorityFee);

        return new GasFees(maxFeePerGas, maxPriorityFee, GAS_LIMIT_ETH_TRANSFER);
    }

    public BigInteger estimateTransactionCost() throws IOException {
        GasFees fees = calculateFees();
        return fees.maxFeePerGas().multiply(fees.gasLimit());
    }

    public record GasFees(
            BigInteger maxFeePerGas,
            BigInteger maxPriorityFeePerGas,
            BigInteger gasLimit
    ) {
    }
}
