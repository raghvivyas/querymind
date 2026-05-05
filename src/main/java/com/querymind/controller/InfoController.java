package com.querymind.controller;

import com.querymind.config.AppProperties;
import com.querymind.service.NlToSqlService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class InfoController {

    private final AppProperties props;
    private final NlToSqlService nlToSql;

    @GetMapping("/info")
    public ResponseEntity<Map<String, Object>> info() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("app",          "QueryMind");
        m.put("version",      "1.0.0");
        m.put("aiEnabled",    nlToSql.isConfigured());
        m.put("maxResultRows",props.getMaxResultRows());
        m.put("timestamp",    Instant.now());
        return ResponseEntity.ok(m);
    }
}
