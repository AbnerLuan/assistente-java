package br.com.confirmia.assistente.logs;

import com.fasterxml.jackson.annotation.JsonProperty;

public record ItemDeLog(long id, @JsonProperty("criado_em") String criadoEm, String nivel, String origem, String mensagem,
		String traceback) {
}
