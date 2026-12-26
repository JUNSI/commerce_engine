package com.deepcommerce.configuration.adapter.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Caller-supplied actor and initiator fields do not establish a Management workspace. */
@RestController
@RequestMapping("/api/v1/approvals")
public class ApprovalController {
    @PostMapping({"", "/{instanceNo}/approve", "/{instanceNo}/reject", "/{instanceNo}/delegate"})
    public ResponseEntity<Void> denyUnverifiedWrite() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
    }

    @GetMapping({"", "/{instanceNo}", "/{instanceNo}/steps"})
    public ResponseEntity<Void> denyUnscopedRead() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
    }
}
