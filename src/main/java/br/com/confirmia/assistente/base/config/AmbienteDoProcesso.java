package br.com.confirmia.assistente.base.config;

import java.util.Map;

/**
 * As variáveis de ambiente do processo (spec 13a, D4): {@code System.getenv()} em produção, um mapa nos testes. A regra "nenhuma
 * ATENDIMENTO_GATEWAY_* no síncrono" varre todas as variáveis do prefixo, inclusive nomes desconhecidos.
 */
public interface AmbienteDoProcesso {

	Map<String, String> variaveis();
}
