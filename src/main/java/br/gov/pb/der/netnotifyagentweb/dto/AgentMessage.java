package br.gov.pb.der.netnotifyagentweb.dto;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AgentMessage(
        @JsonProperty("id")          UUID id,
        @JsonProperty("title")       String title,
        @JsonProperty("content")     String content,
        @JsonProperty("level")       String level,
        @JsonProperty("type")        String type,
        @JsonProperty("user")        String user,
        @JsonProperty("publishedAt") LocalDateTime publishedAt,
        @JsonProperty("expireAt")    LocalDateTime expireAt,
        @JsonProperty("lastSentAt")  LocalDateTime lastSentAt,
        @JsonProperty("agentScope")  String agentScope,
        @JsonProperty("departments") List<DepartmentInfo> departments) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DepartmentInfo(
            @JsonProperty("id")   UUID id,
            @JsonProperty("name") String name) {}
}
