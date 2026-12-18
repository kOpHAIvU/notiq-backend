package com.pdfdesk.service.users.model;

import java.util.List;
import lombok.Data;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;

@Data
@DynamoDbBean
public class Payment {
  private PaymentSubscription subscription;
  private List<PaymentTransaction> transactions;
  private String preferredMethod;
}
