package com.cmg.bedrock.adapter.in.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.cmg.bedrock.adapter.in.security.SecurityProperties.Client;
import com.cmg.bedrock.adapter.in.security.SecurityProperties.Role;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class ApiClientRegistryTest {

  private static final String ANALYST_KEY = "analyst-key-0123456789";
  private static final String OPS_KEY = "ops-key-0123456789abcdef";

  @Test
  void authenticatesEachClientByItsOwnKey() {
    ApiClientRegistry registry =
        registry(
            new Client("analyst", ANALYST_KEY, Set.of(Role.ANALYST)),
            new Client("ops", OPS_KEY, Set.of(Role.OPS)));

    assertThat(registry.authenticate(ANALYST_KEY))
        .hasValueSatisfying(client -> {
          assertThat(client.id()).isEqualTo("analyst");
          assertThat(client.roles()).containsExactly(Role.ANALYST);
        });
    assertThat(registry.authenticate(OPS_KEY))
        .hasValueSatisfying(client -> assertThat(client.id()).isEqualTo("ops"));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "analyst-key-012345678",
        "analyst-key-01234567890",
        "ANALYST-KEY-0123456789",
        " analyst-key-0123456789",
        "something-else-entirely"
      })
  void rejectsKeysThatAreNotAnExactMatch(String presented) {
    ApiClientRegistry registry = registry(new Client("analyst", ANALYST_KEY, Set.of(Role.ANALYST)));

    assertThat(registry.authenticate(presented)).isEmpty();
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = "   ")
  void ignoresClientsWithoutAKey(String missingKey) {
    ApiClientRegistry registry =
        registry(
            new Client("analyst", ANALYST_KEY, Set.of(Role.ANALYST)),
            new Client("ops", missingKey, Set.of(Role.OPS)));

    assertThat(registry.authenticate(ANALYST_KEY)).isPresent();
    assertThat(registry.authenticate("")).isEmpty();
    assertThat(registry.authenticate("   ")).isEmpty();
  }

  @Test
  void refusesToStartWithoutAnAnalystKey() {
    assertThatIllegalStateException()
        .isThrownBy(() -> registry())
        .withMessageContaining("CMG_API_KEY");
    assertThatIllegalStateException()
        .isThrownBy(() ->
            registry(
                new Client("analyst", "", Set.of(Role.ANALYST)),
                new Client("ops", OPS_KEY, Set.of(Role.OPS))))
        .withMessageContaining("No API client with role ANALYST");
  }

  @Test
  void refusesShortKeys() {
    assertThatIllegalStateException()
        .isThrownBy(() -> registry(new Client("analyst", "too-short", Set.of(Role.ANALYST))))
        .withMessageContaining("at least 16 characters")
        .withMessageNotContaining("too-short");
  }

  @Test
  void refusesDuplicateKeys() {
    assertThatIllegalStateException()
        .isThrownBy(() ->
            registry(
                new Client("analyst", ANALYST_KEY, Set.of(Role.ANALYST)),
                new Client("ops", ANALYST_KEY, Set.of(Role.OPS))))
        .withMessageContaining("duplicates another client's key")
        .withMessageNotContaining(ANALYST_KEY);
  }

  @Test
  void clientDescriptionNeverRevealsTheKey() {
    assertThat(new Client("analyst", ANALYST_KEY, Set.of(Role.ANALYST)).toString())
        .isEqualTo("Client[id=analyst, apiKey=<redacted>, roles=[ANALYST]]");
  }

  private static ApiClientRegistry registry(Client... clients) {
    return new ApiClientRegistry(new SecurityProperties(true, List.of(clients)));
  }
}
