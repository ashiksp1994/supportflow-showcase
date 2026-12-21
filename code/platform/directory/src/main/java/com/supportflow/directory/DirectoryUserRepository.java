package com.supportflow.directory;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

interface DirectoryUserRepository extends JpaRepository<DirectoryUser, UUID> {

    List<DirectoryUser> findAllByOrderByNameAsc();
}
