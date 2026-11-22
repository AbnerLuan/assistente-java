package br.com.confirmia.assistente.atendimento.painel;

import java.time.Duration;

/** Quanto o envio pelo painel espera o lock da conversa ({@code ESPERA_LOCK_S}): injetável para os testes de {@code conversa_ocupada}. */
public interface EsperaDoLockDoEnvio {

	Duration espera();
}
