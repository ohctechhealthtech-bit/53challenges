package com.fiftythree.challenges.user;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<UserEntity, String> {

  /** Email comparison is case-insensitive: addresses are normalised to lower case on write. */
  // Email lookups compare the column directly (no lower()): every table is
  // utf8mb4_unicode_ci, which already compares text case-insensitively, and
  // a function around the column would stop MariaDB using its index. This
  // one runs on every signed-in request.
  @Query("select u.role from UserEntity u where u.email = :email")
  Optional<String> findRoleByEmail(@Param("email") String email);

  /**
   * The caller's record id, for audit entries that carry both id and email.
   * Empty when the email belongs to no local user.
   */
  @Query("select u.id from UserEntity u where u.email = :email")
  Optional<String> findIdByEmail(@Param("email") String email);

  /**
   * Id and role for every row with this address, oldest id first. A list on
   * purpose: the table has no unique key on email. Runs once per signed-in
   * request (see CallerResolver.identity).
   */
  @Query("select u.id, u.role from UserEntity u where u.email = :email order by u.id asc")
  List<Object[]> findIdAndRoleByEmail(@Param("email") String email);

  /** Admin addresses, for the alerts that go to whoever is on duty. */
  @Query("select u.email from UserEntity u where u.role = 'admin' "
      + "order by u.email asc")
  List<String> findAdminEmails(org.springframework.data.domain.Limit limit);

  /** Every row for an address (the table has no unique key on email). */
  @Query("select u from UserEntity u where u.email = :email")
  List<UserEntity> findAllByEmail(@Param("email") String email);

  /** Whether any row for this address is suspended. */
  @Query("select count(u) > 0 from UserEntity u where u.email = :email and u.disabled = true")
  boolean isSuspended(@Param("email") String email);
}
