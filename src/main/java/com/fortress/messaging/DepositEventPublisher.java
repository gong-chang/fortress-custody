package com.fortress.messaging;

import com.fortress.config.RabbitMQConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Service;

@Service
public class DepositEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(DepositEventPublisher.class);

    private final RabbitTemplate rabbitTemplate;

    public DepositEventPublisher(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    public void publish(DepositEvent event) {
        String routingKey = buildRoutingKey(event);

        try {
            rabbitTemplate.convertAndSend(
                    RabbitMQConfig.EXCHANGE_NAME,
                    routingKey,
                    event
            );
            log.info("Published deposit event: txHash={}, wallet={}, amount={}, routingKey={}",
                    event.txHash(), event.walletAddress(), event.rawAmount(), routingKey);
        } catch (Exception e) {
            log.error("Failed to publish deposit event: txHash={}, error={}",
                    event.txHash(), e.getMessage(), e);
            throw new RuntimeException("Failed to publish deposit event", e);
        }
    }

    private String buildRoutingKey(DepositEvent event) {
        String tokenType = event.tokenAddress() == null ? "eth" : "erc20";
        return String.format("fortress.deposit.%s.%s", tokenType, event.tokenSymbol().toLowerCase());
    }
}
