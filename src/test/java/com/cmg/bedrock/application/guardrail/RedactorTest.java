package com.cmg.bedrock.application.guardrail;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class RedactorTest {

  private final Redactor redactor = new Redactor();

  @Nested
  class PersonalData {

    @ParameterizedTest
    @CsvSource({
      "'Ask j.smith@example.com for the axe',        'Ask [REDACTED:EMAIL] for the axe'",
      "'first.last+desk@sub.bank.co.uk confirmed',   '[REDACTED:EMAIL] confirmed'",
      "'(trader_1@bank.com)',                        '([REDACTED:EMAIL])'"
    })
    void masksEmailAddresses(String input, String expected) {
      assertThat(redactor.redact(input).text()).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(
        strings = {"+44 20 7946 0958", "+1 212 555 0100", "+1 (212) 555-0100", "+442079460958"})
    void masksInternationalPhoneNumbers(String phone) {
      RedactionResult result = redactor.redact("Call " + phone + " before the close.");

      assertThat(result.text()).isEqualTo("Call [REDACTED:PHONE] before the close.");
      assertThat(result.counts()).containsExactly(Map.entry(RedactionType.PHONE, 1));
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          "4111111111111111",
          "4111 1111 1111 1111",
          "4012-8888-8888-1881",
          "378282246310005"
        })
    void masksPaymentCardNumbersThatPassTheLuhnCheck(String card) {
      assertThat(redactor.redact("Card " + card + " on file").text())
          .isEqualTo("Card [REDACTED:PAYMENT_CARD] on file");
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          "GB82 WEST 1234 5698 7654 32",
          "GB82WEST12345698765432",
          "DE89 3704 0044 0532 0130 00",
          "BE68 5390 0754 7034"
        })
    void masksIbansThatPassTheMod97Check(String iban) {
      assertThat(redactor.redact("Settle to " + iban + " today").text())
          .isEqualTo("Settle to [REDACTED:IBAN] today");
    }

    @Test
    void masksAnIbanWithoutSwallowingTheUpperCaseWordThatFollows() {
      assertThat(redactor.redact("Pay BE68 5390 0754 7034 SELL 500 lots").text())
          .isEqualTo("Pay [REDACTED:IBAN] SELL 500 lots");
    }

    @Test
    void masksSocialSecurityAndAccountNumbers() {
      RedactionResult result =
          redactor.redact("SSN 123-45-6789; acct no. 12345678; Account: 000123456789");

      assertThat(result.text())
          .isEqualTo(
              "SSN [REDACTED:US_SSN]; acct no. [REDACTED:ACCOUNT_NUMBER];"
                  + " Account: [REDACTED:ACCOUNT_NUMBER]");
      assertThat(result.counts())
          .containsOnly(
              Map.entry(RedactionType.US_SSN, 1), Map.entry(RedactionType.ACCOUNT_NUMBER, 2));
    }
  }

  @Nested
  class Secrets {

    @Test
    void masksAwsAccessKeyIds() {
      assertThat(redactor.redact("key AKIAIOSFODNN7EXAMPLE leaked").text())
          .isEqualTo("key [REDACTED:AWS_ACCESS_KEY] leaked");
    }

    @ParameterizedTest
    @CsvSource({
      "'password: hunter2!',                          'password: [REDACTED:CREDENTIAL]'",
      "'PASSWORD=S3cret-Value',                       'PASSWORD=[REDACTED:CREDENTIAL]'",
      "'api_key = \"abcd1234efgh\"',                  'api_key = \"[REDACTED:CREDENTIAL]\"'",
      "'aws_secret_access_key=wJalrXUtnFEMI/K7MDENG', 'aws_secret_access_key=[REDACTED:CREDENTIAL]'",
      "'{\"client_secret\":\"s3cr3t-value\"}',        '{\"client_secret\":\"[REDACTED:CREDENTIAL]\"}'"
    })
    void masksCredentialAssignmentsButKeepsTheKeyName(String input, String expected) {
      assertThat(redactor.redact(input).text()).isEqualTo(expected);
    }

    @Test
    void masksBearerTokensAndJwts() {
      String jwt = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJ0cmFkZXItMSJ9.c2lnbmF0dXJlLXZhbHVlLTEyMw";

      assertThat(redactor.redact("Authorization: Bearer abcdefghijklmnop0123456789").text())
          .isEqualTo("Authorization: Bearer [REDACTED:BEARER_TOKEN]");
      assertThat(redactor.redact("token " + jwt + " expired").text())
          .isEqualTo("token [REDACTED:JWT] expired");
    }

    @Test
    void masksPemPrivateKeyBlocksAcrossLines() {
      String pem =
          """
          -----BEGIN RSA PRIVATE KEY-----
          MIIEowIBAAKCAQEAexamplekeymaterial
          -----END RSA PRIVATE KEY-----\
          """;

      RedactionResult result = redactor.redact("key follows\n" + pem + "\nend");

      assertThat(result.text()).isEqualTo("key follows\n[REDACTED:PRIVATE_KEY]\nend");
    }

    @Test
    void doesNotDoubleCountASecretMatchedByAMoreSpecificRule() {
      RedactionResult result = redactor.redact("api_key=AKIAIOSFODNN7EXAMPLE");

      assertThat(result.text()).isEqualTo("api_key=[REDACTED:AWS_ACCESS_KEY]");
      assertThat(result.counts()).containsExactly(Map.entry(RedactionType.AWS_ACCESS_KEY, 1));
    }
  }

  /** Market data must survive redaction, otherwise the workflows lose the facts they reason on. */
  @Nested
  class MarketDataIsPreserved {

    @ParameterizedTest
    @ValueSource(
        strings = {
          "Two-way flow in US0378331005 and GB0002634946 AAPL BUY 500",
          "Notional 25,000,000 USD at 99.875, DV01 4,250 per bp",
          "10y UST sold off 6bp; 2s10s steepened +3.5bp to 41.25",
          "Trade ref TRD-20261222-000184 booked 2026-12-22T09:15:00Z",
          "Limit LMT-RATES-VAR-001 at 92% utilisation, VaR 4.6m vs 5.0m",
          "CUSIP 912828U81, quantity 1000000, price 101-16+",
          "EURUSD 1.0842/44, size +150 200 lots",
          "Secret to this rally: positioning. Password protected files are unaffected."
        })
    void leavesIdentifiersPricesAndQuantitiesUntouched(String text) {
      RedactionResult result = redactor.redact(text);

      assertThat(result.text()).isEqualTo(text);
      assertThat(result.redacted()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          "4111111111111112",
          "1234 5678 9012 3456",
          "12345678901234567890123",
          "GB82 WEST 1234 5698 7654 33",
          "987-65-4321",
          "000-12-3456"
        })
    void leavesChecksumInvalidLookalikesUntouched(String lookalike) {
      String text = "Value " + lookalike + " quoted";

      assertThat(redactor.redact(text).text()).isEqualTo(text);
    }
  }

  @Nested
  class Behaviour {

    @Test
    void countsEveryOccurrencePerType() {
      RedactionResult result =
          redactor.redact("a@x.com, b@y.org and +44 20 7946 0958; card 4111111111111111");

      assertThat(result.counts())
          .containsOnly(
              Map.entry(RedactionType.EMAIL, 2),
              Map.entry(RedactionType.PHONE, 1),
              Map.entry(RedactionType.PAYMENT_CARD, 1));
    }

    @Test
    void isIdempotent() {
      String once =
          redactor
              .redact("j.smith@example.com password=hunter2 GB82 WEST 1234 5698 7654 32")
              .text();

      RedactionResult twice = redactor.redact(once);

      assertThat(twice.text()).isEqualTo(once);
      assertThat(twice.redacted()).isFalse();
    }

    @Test
    void handlesEmptyAndPlainText() {
      assertThat(redactor.redact("").text()).isEmpty();
      assertThat(redactor.redact("Nothing sensitive here.").redacted()).isFalse();
    }

    @Test
    void neverReturnsTheRedactedValueInTheResult() {
      RedactionResult result = redactor.redact("Reach me at j.smith@example.com");

      assertThat(result.toString()).doesNotContain("j.smith");
    }
  }
}
