package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;

/** DG7.4 com a AG6: a equipe põe uma conversa na lista de espera (ou a tira) pelo grupo; o aviso da espera segue o liga/desliga. */
class ListaDeEsperaNoGrupoTest extends BaseDoGrupoDaAgenda {

	@Test
	void entra_e_sai_da_lista_pelo_grupo_e_a_lista_desligada_recusa() {
		long conversa = semearConversa(numA, CLI, "Ana Teste", "ia");
		semearAg("UPDATE agenda SET lista_de_espera = true WHERE id = 1");
		roteiro(ferramenta("agenda_lista_de_espera",
				Map.of("conversa_id", conversa, "servico_id", 1, "dias", java.util.List.of("qui"), "periodos", java.util.List.of("tarde"))),
				ferramenta("responder", resp("ok", false)));
		equipeDiz("agenda põe a Ana na espera do corte, quinta à tarde");
		assertThat(contarDaAgenda("agenda_espera")).isEqualTo(1);
		assertThat(jdbc.sql("SELECT origem FROM agenda_espera").query(String.class).single()).isEqualTo("grupo");
		assertThat(aoGrupo().getFirst()).startsWith("⏳").contains("Ana Teste");

		roteiro(ferramenta("agenda_lista_de_espera", Map.of("conversa_id", conversa, "servico_id", 1, "sair", true)),
				ferramenta("responder", resp("ok", false)));
		equipeDiz("agenda tira a Ana da espera");
		assertThat(jdbc.sql("SELECT count(*) FROM agenda_espera WHERE situacao IN ('ativa', 'ofertada')").query(Long.class).single()).isZero();

		semearAg("UPDATE agenda SET lista_de_espera = false WHERE id = 1");
		roteiro(ferramenta("agenda_lista_de_espera", Map.of("conversa_id", conversa, "servico_id", 1)),
				ferramenta("responder", resp("A lista de espera está desligada.", false)));
		equipeDiz("agenda põe a Ana na espera");
		assertThat(jdbc.sql("SELECT count(*) FROM agenda_espera WHERE situacao IN ('ativa', 'ofertada')").query(Long.class).single()).isZero();
		assertThat(chamadas().getLast().json().toString()).contains("ferramenta_indisponivel");
	}
}
