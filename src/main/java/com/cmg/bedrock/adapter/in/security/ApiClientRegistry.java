package com.cmg.bedrock.adapter.in.security;

import com.cmg.bedrock.adapter.in.security.SecurityProperties.Role;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Holds the configured API clients and authenticates presented keys against them.
 *
 * <p>Keys are kept only as SHA-256 digests and compared in constant time, and every configured
 * client is compared on every attempt, so response timing reveals neither key material nor which
 * client a near-miss belonged to. The registry fails closed: the application will not start without
 * at least one usable key holding the {@code ANALYST} role.
 */
@Component
public final class ApiClientRegistry {

  static final int MIN_KEY_LENGTH = 16;

  private static final Logger log = LoggerFactory.getLogger(ApiClientRegistry.class);

  private final List<RegisteredClient> clients;

  public ApiClientRegistry(SecurityProperties properties) {
    List<RegisteredClient> registered = new ArrayList<>();
    for (SecurityProperties.Client client : properties.clients()) {
      if (!StringUtils.hasText(client.apiKey())) {
        log.atWarn()
            .addKeyValue("clientId", client.id())
            .log("API client has no key configured and is disabled");
        continue;
      }
      if (client.apiKey().length() < MIN_KEY_LENGTH) {
        throw new IllegalStateException(
            "API key for client '%s' must be at least %d characters"
                .formatted(client.id(), MIN_KEY_LENGTH));
      }
      byte[] digest = sha256(client.apiKey());
      if (registered.stream().anyMatch(other -> MessageDigest.isEqual(other.keyDigest, digest))) {
        throw new IllegalStateException(
            "API key for client '%s' duplicates another client's key".formatted(client.id()));
      }
      registered.add(new RegisteredClient(client.id(), Set.copyOf(client.roles()), digest));
    }
    if (registered.stream().noneMatch(client -> client.roles.contains(Role.ANALYST))) {
      throw new IllegalStateException(
          "No API client with role ANALYST has a key configured. Set CMG_API_KEY to a secret of"
              + " at least %d characters.".formatted(MIN_KEY_LENGTH));
    }
    this.clients = List.copyOf(registered);
  }

  /** Returns the client owning {@code presentedKey}, or empty if the key is unknown. */
  public Optional<ApiClient> authenticate(String presentedKey) {
    byte[] presented = sha256(presentedKey);
    RegisteredClient match = null;
    for (RegisteredClient client : clients) {
      if (MessageDigest.isEqual(client.keyDigest, presented)) {
        match = client;
      }
    }
    return Optional.ofNullable(match).map(client -> new ApiClient(client.id, client.roles));
  }

  private static byte[] sha256(String value) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is required by the Java platform", e);
    }
  }

  /** An authenticated API client. */
  public record ApiClient(String id, Set<Role> roles) {}

  private record RegisteredClient(String id, Set<Role> roles, byte[] keyDigest) {}
}
