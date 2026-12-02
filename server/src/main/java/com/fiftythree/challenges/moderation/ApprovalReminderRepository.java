package com.fiftythree.challenges.moderation;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ApprovalReminderRepository extends JpaRepository<ApprovalReminderEntity, String> {}
