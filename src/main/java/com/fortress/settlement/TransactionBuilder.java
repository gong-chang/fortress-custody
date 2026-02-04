package com.fortress.settlement;

import com.fortress.security.KmsService;
import com.fortress.settlement.GasStationService.GasFees;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.web3j.crypto.RawTransaction;
import org.web3j.crypto.Sign.SignatureData;
import org.web3j.crypto.TransactionEncoder;
import org.web3j.utils.Numeric;

import java.math.BigInteger;

@Service
public class TransactionBuilder {

    private final KmsService kmsService;
    private final long chainId;

    public TransactionBuilder(KmsService kmsService,
                              @Value("${web3j.network-id:1}") long chainId) {
        this.kmsService = kmsService;
        this.chainId = chainId;
    }

    public RawTransaction buildEip1559Transaction(
            long nonce,
            GasFees gasFees,
            String toAddress,
            BigInteger value) {

        return RawTransaction.createEtherTransaction(
                chainId,
                BigInteger.valueOf(nonce),
                gasFees.gasLimit(),
                toAddress,
                value,
                gasFees.maxPriorityFeePerGas(),
                gasFees.maxFeePerGas()
        );
    }

    public byte[] signTransaction(RawTransaction rawTransaction) {
        // Encode the transaction for signing
        byte[] encodedTransaction = TransactionEncoder.encode(rawTransaction, chainId);
        byte[] transactionHash = org.web3j.crypto.Hash.sha3(encodedTransaction);

        // Sign using KMS
        SignatureData signatureData = kmsService.sign(transactionHash);

        // Encode the signed transaction using Web3j's built-in encoder
        return TransactionEncoder.encode(rawTransaction, signatureData);
    }

    public String encodeToHex(byte[] signedTransaction) {
        return Numeric.toHexString(signedTransaction);
    }
}
