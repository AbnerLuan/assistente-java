package br.com.confirmia.assistente.painel;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** QA do lote 4 (CAX14.4): as contagens de números do topo nos casos de borda (nenhum, todos desativados, desconectados). Perfil ATENDIMENTO. */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste"})
class StatusDosNumerosQaTest extends BaseDePainel {


	@Test
	void cax14_4_qa_sem_nenhum_numero_tudo_zero() {
		var n = corpo(obter("/api/status", tokenDoDono())).get("numeros");
		assertThat(n.get("ativos").asLong()).isZero();
		assertThat(n.get("conectados").asLong()).isZero();
		assertThat(n.get("desativados").asLong()).isZero();
	}

	@Test
	void cax14_4_qa_todos_desativados_inclusive_conectado_nao_conta_como_conectado() {
		numero("atend-a", "A", 1, 0, "conectado");
		numero("atend-b", "B", 0, 0, "desconectado");
		numero("atend-c", "C", 0, 0, "conectado");
		var n = corpo(obter("/api/status", tokenDoDono())).get("numeros");
		assertThat(n.get("ativos").asLong()).isZero();
		assertThat(n.get("conectados").asLong()).isZero();
		assertThat(n.get("desativados").asLong()).isEqualTo(3);
	}

	@Test
	void cax14_4_qa_ativos_desconectados_e_desativados_somam_o_cadastro_sem_dupla_contagem() {
		numero("atend-a", "A", 1, 1, "conectado");
		numero("atend-b", "B", 0, 1, "desconectado");
		numero("atend-c", "C", 0, 1, "desconectado");
		numero("atend-d", "D", 0, 0, "desconectado");
		var n = corpo(obter("/api/status", tokenDoDono())).get("numeros");
		assertThat(n.get("ativos").asLong()).isEqualTo(3);
		assertThat(n.get("conectados").asLong()).isEqualTo(1);
		assertThat(n.get("desativados").asLong()).isEqualTo(1);
		assertThat(n.get("ativos").asLong() + n.get("desativados").asLong()).isEqualTo(4);
	}

	@Test
	void cax14_4_qa_sem_token_o_status_continua_recusado() {
		assertThat(status(obter("/api/status", null))).isEqualTo(401);
	}
}
