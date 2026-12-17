package com.braintreepayments.api.threedsecure

/**
 * The transfer type for an account funding transaction (AFT) associated with a 3D Secure lookup.
 */
enum class ThreeDSecureTransferType(internal val stringValue: String) {
    ACCOUNT_TO_ACCOUNT("account_to_account"),
    AGENT_CASH_OUT("agent_cash_out"),
    BOLETO_TICKET("boleto_ticket"),
    BUSINESS_TO_BUSINESS("business_to_business"),
    CREDIT_CARD_BILL_PAYMENT("credit_card_bill_payment"),
    FUND_DISBURSEMENT("fund_disbursement"),
    FUND_TRANSFER("fund_transfer"),
    MERCHANT_DISBURSEMENT("merchant_disbursement"),
    OWN_DEBIT_PREPAID_TRANSFER("own_debit_prepaid_transfer"),
    PAYROLL_DISBURSEMENT("payroll_disbursement"),
    PERSON_TO_PERSON("person_to_person"),
    PERSON_TO_PERSON_BANK_INITIATED("person_to_person_bank_initiated"),
    PERSON_TO_PERSON_CARD_ACCOUNT("person_to_person_card_account"),
    PREPAID_TOP_UP("prepaid_top_up"),
    WALLET_TRANSFER("wallet_transfer")
}
