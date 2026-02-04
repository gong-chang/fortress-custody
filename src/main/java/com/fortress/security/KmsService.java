package com.fortress.security;

import org.web3j.crypto.Sign.SignatureData;

public interface KmsService {

    SignatureData sign(byte[] dataHash);

    String getAddress();
}
