package com.pdfdesk.service.security;

/** The request has no valid bearer token but asked for something that needs a signed-in user. */
public class UnauthenticatedException extends RuntimeException {
  public UnauthenticatedException() {
    super("Please sign in.");
  }
}
