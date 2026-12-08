package br.com.confirmia.assistente.equipe;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

/** Spec X lote 3, CAX13.7: a entrada em Atualizações existe, é para clientes e equipe e não tem termo interno. */
class NovidadesDoEstadoDaIaTest {

	@Test
	void cax13_7_a_entrada_existe_e_nao_tem_termo_interno() throws Exception {
		String todas;
		try (var in = getClass().getResourceAsStream("/novidades.md")) {
			todas = new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
		int inicio = todas.indexOf("## 2026-12-08 — O estado da IA diz a mesma coisa em todas as telas");
		assertThat(inicio).as("a entrada do lote 3").isGreaterThanOrEqualTo(0);
		int fim = todas.indexOf("\n## ", inicio + 5);
		String entrada = fim < 0 ? todas.substring(inicio) : todas.substring(inicio, fim);
		assertThat(entrada).contains("- Para: clientes e equipe");
		assertThat(entrada.toLowerCase()).doesNotContain("sombra").doesNotContain("ver como").doesNotContain("ficha do cliente")
				.doesNotContain("atendimento_config").doesNotContain("acompanhado_ate").doesNotContain("tabela");
	}
}
