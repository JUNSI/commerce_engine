package com.deepcommerce.scheduler.application.handler;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
public class JobHandlerRegistry {

    private final Map<String, JobHandler> handlers;

    public JobHandlerRegistry(List<JobHandler> handlerList) {
        this.handlers = handlerList.stream()
                .collect(Collectors.toMap(JobHandler::jobType, Function.identity()));
    }

    public Optional<JobHandler> get(String jobType) {
        return Optional.ofNullable(handlers.get(jobType));
    }
}
