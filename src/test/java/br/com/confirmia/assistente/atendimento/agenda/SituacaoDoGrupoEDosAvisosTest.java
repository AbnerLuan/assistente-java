package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import tools.jackson.databind.JsonNode;

/** CAG8.1 (DG8.6): a ficha mostra o grupo da equipe e os avisos ao dono que a AG7 grava ({@code grupo_interno_jid}, {@code agenda_aviso_telefone}, {@code agenda.avisos_json}). */
class SituacaoDoGrupoEDosAvisosTest extends BaseDaAgendaNoPainel {

	private JsonNode situacao() {
		var r = get(tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), CLIENTE, "ver", null)), "/api/cliente/agenda/situacao");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		return corpo(r);
	}

	@Test
	void sem_grupo_e_sem_telefone_do_dono_os_dois_campos_vem_falsos() {
		JsonNode s = situacao();
		assertThat(s.get("grupo_configurado").asBoolean()).isFalse();
		assertThat(s.get("avisos_ao_dono").asBoolean()).isFalse();
	}

	@Test
	void com_grupo_no_numero_da_agenda_e_telefone_do_dono_os_dois_campos_vem_verdadeiros() {
		PostgresDeTeste.compartilhado().semearComoDono(CLIENTE,
				"UPDATE atendimento_config SET grupo_interno_jid = '120363000000000001@g.us' WHERE numero_id = " + NUMERO,
				"INSERT INTO agenda_aviso_telefone (agenda_id, telefone, criado_em) VALUES (" + agendaId + ", '5500000000999', now())");
		JsonNode s = situacao();
		assertThat(s.get("grupo_configurado").asBoolean()).isTrue();
		assertThat(s.get("avisos_ao_dono").asBoolean()).isTrue();
	}

	@Test
	void telefone_cadastrado_com_todos_os_avisos_desligados_nao_conta_como_avisos_ligados() {
		PostgresDeTeste.compartilhado().semearComoDono(CLIENTE,
				"INSERT INTO agenda_aviso_telefone (agenda_id, telefone, criado_em) VALUES (" + agendaId + ", '5500000000999', now())",
				"UPDATE agenda SET avisos_json = '{\"marcado_ia\":false,\"remarcado_ia\":false,\"cancelado_ia\":false,\"pendente\":false,\"espera\":false,\"resumo\":false,\"sem_confirmacao\":false}'::jsonb WHERE id = "
						+ agendaId);
		assertThat(situacao().get("avisos_ao_dono").asBoolean()).isFalse();
	}
}
