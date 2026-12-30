package com.cmg.bedrock.domain.risk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class LimitAssessmentTest {

  @ParameterizedTest(name = "observed {1} against limit {0} is {3} at {2}%")
  @CsvSource({
    // limit, observed, utilisationPct, severity, breached, escalation, excess
    "5000000, 0,        0.00,   WARNING,  false, false, 0",
    "5000000, 4600000,  92.00,  WARNING,  false, false, 0",
    "5000000, 5000000,  100.00, WARNING,  false, false, 0",
    "5000000, 5000100,  100.01, MINOR,    true,  false, 100",
    "5000000, 5500000,  110.00, MINOR,    true,  false, 500000",
    "5000000, 5500001,  110.01, MAJOR,    true,  true,  500001",
    "5000000, 5900000,  118.00, MAJOR,    true,  true,  900000",
    "5000000, 6250000,  125.00, MAJOR,    true,  true,  1250000",
    "5000000, 6250001,  125.01, CRITICAL, true,  true,  1250001",
    "5000000, 20000000, 400.00, CRITICAL, true,  true,  15000000",
    "3,       1,        33.34,  WARNING,  false, false, 0",
    "0.0001,  0.0002,   200.00, CRITICAL, true,  true,  0.0001"
  })
  void bandsUtilisationAndReportsConsistentFigures(
      BigDecimal limit,
      BigDecimal observed,
      BigDecimal expectedUtilisation,
      BreachSeverity expectedSeverity,
      boolean expectedBreached,
      boolean expectedEscalation,
      BigDecimal expectedExcess) {
    LimitAssessment assessment = LimitAssessment.of(limit, observed);

    assertThat(assessment.utilisationPct()).isEqualByComparingTo(expectedUtilisation);
    assertThat(assessment.utilisationPct().scale()).isEqualTo(2);
    assertThat(assessment.severity()).isEqualTo(expectedSeverity);
    assertThat(assessment.breached()).isEqualTo(expectedBreached);
    assertThat(assessment.escalationRequired()).isEqualTo(expectedEscalation);
    assertThat(assessment.excessAmount()).isEqualByComparingTo(expectedExcess);
  }

  @Test
  void reportedUtilisationNeverUnderstatesAMarginalBreach() {
    LimitAssessment assessment =
        LimitAssessment.of(new BigDecimal("1000000000"), new BigDecimal("1000000001"));

    assertThat(assessment.breached()).isTrue();
    assertThat(assessment.utilisationPct()).isEqualByComparingTo("100.01");
    assertThat(assessment.excessAmount()).isEqualByComparingTo("1");
  }

  @Test
  void rejectsNonPositiveLimitAndNegativeObservation() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> LimitAssessment.of(BigDecimal.ZERO, BigDecimal.ONE))
        .withMessageContaining("limitValue");
    assertThatIllegalArgumentException()
        .isThrownBy(() -> LimitAssessment.of(BigDecimal.ONE, new BigDecimal("-1")))
        .withMessageContaining("observedValue");
  }
}
