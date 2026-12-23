package com.cmg.bedrock.application.engine;

/** Result of parsing and validating raw model text against a workflow's output contract. */
public sealed interface ParseResult<O> {

  /**
   * The output satisfied the contract.
   *
   * @param redacted whether sensitive-looking values in the output had to be masked
   */
  record Valid<O>(O value, boolean redacted) implements ParseResult<O> {}

  /**
   * The output violated the contract.
   *
   * @param reason a description of the violation that never contains model output
   */
  record Invalid<O>(String reason) implements ParseResult<O> {}
}
