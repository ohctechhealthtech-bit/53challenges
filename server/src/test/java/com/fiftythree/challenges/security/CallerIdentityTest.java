package com.fiftythree.challenges.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fiftythree.challenges.user.UserRepository;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** The once-per-request caller resolution behind the entity API 500 fix. */
class CallerIdentityTest {

  private UserRepository users;
  private CallerResolver resolver;

  @BeforeEach
  void setUp() {
    users = mock(UserRepository.class);
    resolver = new CallerResolver(mock(CustomSessionVerifier.class), users);
    RequestContextHolder.setRequestAttributes(
        new ServletRequestAttributes(new MockHttpServletRequest()));
    SecurityContextHolder.getContext().setAuthentication(
        new UsernamePasswordAuthenticationToken("Member@Example.com", null, List.of()));
  }

  @AfterEach
  void tearDown() {
    SecurityContextHolder.clearContext();
    RequestContextHolder.resetRequestAttributes();
  }

  @Test
  void resolvesOncePerRequest() {
    when(users.findIdAndRoleByEmail("member@example.com"))
        .thenReturn(List.<Object[]>of(new Object[] {"u1", "admin"}));

    assertEquals("member@example.com", resolver.email(null));
    assertTrue(resolver.isAdmin(null));
    assertEquals("u1", resolver.userId(null));
    resolver.email(null);

    verify(users, times(1)).findIdAndRoleByEmail("member@example.com");
    verify(users, times(1)).isSuspended("member@example.com");
  }

  @Test
  void duplicateRowsNoLongerThrow() {
    when(users.findIdAndRoleByEmail("member@example.com")).thenReturn(List.<Object[]>of(
        new Object[] {"u1", "admin"}, new Object[] {"u2", "user"}));

    assertEquals("u1", resolver.userId(null));
    assertFalse(resolver.isAdmin(null), "admin only when every row agrees");
  }

  @Test
  void aDatabaseFaultIsSignedInButNotAdmin() {
    when(users.findIdAndRoleByEmail("member@example.com"))
        .thenThrow(new org.springframework.dao.DataAccessResourceFailureException("gone"));

    assertEquals("member@example.com", resolver.email(null));
    assertNull(resolver.userId(null));
    assertFalse(resolver.isAdmin(null));
  }

  @Test
  void suspendedIsSignedOut() {
    when(users.isSuspended("member@example.com")).thenReturn(true);

    assertNull(resolver.email(null));
    assertFalse(resolver.isAdmin(null));
  }
}
