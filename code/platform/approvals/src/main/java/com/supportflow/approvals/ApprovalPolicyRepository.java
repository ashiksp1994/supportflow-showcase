package com.supportflow.approvals;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

interface ApprovalPolicyRepository extends JpaRepository<ApprovalPolicy, UUID> {

    Optional<ApprovalPolicy> findByKind(String kind);
}
