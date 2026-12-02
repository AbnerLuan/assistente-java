package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;

/**
 * CAG4.11: a quinta chamada de ferramenta da agenda, ferramenta fora da lista, texto solto, duas chamadas na mesma resposta, resposta cortada e prazo estourado terminam em
 * {@code fora_do_contrato} (ou no erro de transporte), e o que ficou gravado é só o que uma ferramenta já tinha devolvido ok.
 */
class LimitesDoLacoTest extends BaseDaAgendaNaIa {

	private static final Map<String, Object> HORARIOS = Map.of("servico_id", 1);

	private String erroDoPedido() {
		return (String) pedidos().getLast().get("erro");
	}

	@Test
	void cag4_11_a_quinta_chamada_de_ferramenta_da_agenda_e_fora_do_contrato_e_o_que_gravou_antes_fica() {
		ligar("ia_primeiro");
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		roteiro(ferramenta("agenda_marcar", Map.of("servico_id", 1, "inicio", "2026-10-19T15:00:00-03:00", "nome", "Ana")),
				ferramenta("agenda_horarios", HORARIOS),
				ferramenta("agenda_horarios", HORARIOS), ferramenta("agenda_horarios", HORARIOS), ferramenta("agenda_horarios", HORARIOS),
				responder("nunca chega"));
		cicloCom("quero cortar");
		assertThat(erroDoPedido()).isEqualTo("fora_do_contrato");
		assertThat(chamadas()).as("quatro ferramentas executadas e a quinta recusada").hasSize(5);
		esperarAte(() -> !enviadasAo(CLI).isEmpty() && !enviadasAo(GRUPO_INTERNO).isEmpty(), 15);
		assertThat(enviadasAo(CLI)).as("o contato recebe a mensagem padrão do que foi gravado").containsExactly("Marcado: segunda, 19/10, às 15:00.");
		assertThat(enviadasAo(GRUPO_INTERNO)).as("e a equipe, o aviso da marcação")
				.containsExactly("📅 Marcado pela IA: Corte · segunda, 19/10, às 15:00 · Ana");
		assertThat(contarDaAgenda("agenda_compromisso")).as("a marcação que a ferramenta já tinha devolvido ok fica").isEqualTo(1);
		esperarAte(() -> contarDaAgenda("agenda_envio") >= 1, 15);
		assertThat(pedidos().getLast().get("agenda_json").toString()).contains("\"voltas\":5").contains("\"acao\":\"marcar\"");
	}

	@Test
	void cag4_11_ferramenta_fora_da_lista_texto_solto_duas_chamadas_e_resposta_cortada() {
		ligar("ia_primeiro");
		roteiro(ferramenta("web_search", Map.of("query", "x")));
		cicloCom("oi");
		assertThat(erroDoPedido()).isEqualTo("fora_do_contrato");
		assertThat(chamadas()).hasSize(1);

		roteiro(Nuvem.texto("claro, marco já"));
		cicloCom("pode ser");
		assertThat(erroDoPedido()).isEqualTo("fora_do_contrato");

		roteiro(Nuvem.duasFerramentas(Map.of("acao", "nao_responder", "motivo", "x"), Map.of("acao", "nao_responder", "motivo", "y")));
		cicloCom("duas");
		assertThat(erroDoPedido()).isEqualTo("fora_do_contrato");

		roteiro(Nuvem.maxTokens(Map.of("acao", "nao_responder", "motivo", "x")));
		cicloCom("cortada");
		assertThat(erroDoPedido()).isEqualTo("fora_do_contrato");
		assertThat(contarDaAgenda("agenda_compromisso")).isZero();
	}

	@Test
	void cag4_11_prazo_estourado_no_meio_do_laco_nao_grava_nada() {
		ligar("ia_primeiro");
		roteiro(ferramenta("agenda_horarios", HORARIOS));
		br.com.confirmia.assistente.agentes.PonteDasFalsas.nuvemPadrao(Nuvem.silencio());
		cicloCom("oi");
		assertThat(erroDoPedido()).as("o cliente da nuvem estoura o tempo na segunda volta").isEqualTo("timeout");
		assertThat(contarDaAgenda("agenda_compromisso")).isZero();
		assertThat(enviadasAo(CLI)).isEmpty();
	}
}
