package br.com.confirmia.assistente.agenda.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.agenda.Autor;
import br.com.confirmia.assistente.agenda.Origem;
import br.com.confirmia.assistente.agenda.PedidoDeMarcacao;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import tools.jackson.databind.JsonNode;

/**
 * CAG3.10 (spec AG3, DAG3.10): as {@code acoes} de cada compromisso saem da máquina de estados do servidor (situação x início passado), a ação fora da tabela é 409 {@code transicao_invalida}
 * e aprovar pelo painel só muda a situação, sem mensagem ao contato.
 */
class AcoesDoCompromissoTest extends BaseDoCalendario {

	private static final String DIA = "2026-10-16";

	private List<String> acoes(JsonNode compromisso) {
		var lista = new ArrayList<String>();
		compromisso.get("acoes").forEach(a -> lista.add(a.asString()));
		return lista;
	}

	private JsonNode ler(long id) {
		var dia = corpo(get(recepcao, "/compromissos?de=" + DIA + "&ate=" + DIA + "&cancelados=true"));
		for (JsonNode c : dia) {
			if (c.get("id").asLong() == id) {
				return c;
			}
		}
		throw new AssertionError("compromisso " + id + " não está no dia");
	}

	private JsonNode agir(long id, String acao) {
		var r = post(recepcao, "/compromissos/" + id + "/" + acao, acao.equals("cancelar") ? "{\"avisar_contato\":false}" : null);
		assertThat(status(r)).as(acao + ": " + texto(r)).isEqualTo(200);
		return acao.equals("cancelar") ? corpo(r).get("compromisso") : corpo(r);
	}

	private long pendente(String inicio) {
		var ini = LocalDateTime.parse(inicio).atZone(SP).toInstant();
		return ForaDoContexto.chamar(() -> ContextoDoCliente.executar(new IdDoCliente(2),
				() -> operacoes.marcar(new PedidoDeMarcacao(agendaId, limpeza, null, ini, null, null,
						new PedidoDeMarcacao.Contato(null, "Pendente Teste", null), Origem.PAINEL, false, true, "", null, new Autor(Origem.PAINEL, 291L)))))
				.id();
	}

	@Test
	void cag3_10_a_tabela_de_acoes_por_situacao_antes_e_depois_do_inicio() {
		long id = marcar(DIA + "T10:00", "Ana Teste").get("id").asLong();
		assertThat(acoes(ler(id))).as("marcado, antes do início").containsExactly("confirmar", "mover", "cancelar");

		assertThat(acoes(agir(id, "confirmar"))).as("confirmado, antes do início").containsExactly("mover", "cancelar");

		irPara(LocalDateTime.of(2026, 10, 16, 10, 30));
		assertThat(acoes(ler(id))).as("confirmado, depois do início").containsExactly("mover", "cancelar", "atendido", "falta");
		var atendido = agir(id, "atendido");
		assertThat(atendido.get("situacao").asString()).isEqualTo("atendido");
		assertThat(acoes(atendido)).as("atendido: só a correção").containsExactly("falta");
		var faltou = agir(id, "falta");
		assertThat(faltou.get("situacao").asString()).isEqualTo("faltou");
		assertThat(acoes(faltou)).as("faltou: só a correção").containsExactly("atendido");
	}

	@Test
	void cag3_10_marcado_depois_do_inicio_ganha_atendido_e_falta_e_cancelado_nao_tem_acao() {
		long id = marcar(DIA + "T10:00", "Ana Teste").get("id").asLong();
		irPara(LocalDateTime.of(2026, 10, 16, 10, 30));
		assertThat(acoes(ler(id))).containsExactly("confirmar", "mover", "cancelar", "atendido", "falta");
		var cancelado = agir(id, "cancelar");
		assertThat(cancelado.get("situacao").asString()).isEqualTo("cancelado");
		assertThat(acoes(cancelado)).isEmpty();
	}

	@Test
	void cag3_10_pendente_aprova_para_marcado_sem_enviar_mensagem_nenhuma() {
		long id = pendente(DIA + "T11:00");
		var lido = ler(id);
		assertThat(lido.get("situacao").asString()).isEqualTo("pendente");
		assertThat(acoes(lido)).containsExactly("aprovar", "mover", "cancelar");
		assertThat(lido.get("pendente_ate").asString()).as("pendente_ate no deslocamento da agenda").endsWith("-03:00");
		var aprovado = agir(id, "aprovar");
		assertThat(aprovado.get("situacao").asString()).isEqualTo("marcado");
		assertThat(aprovado.get("pendente_ate").isNull()).isTrue();
		assertThat(acoes(aprovado)).containsExactly("confirmar", "mover", "cancelar");
		assertThat(evo.pedidos().stream().filter(p -> p.caminho().startsWith("/message/")).toList()).as("a mensagem de confirmação é da AG4: aqui nada sai")
				.isEmpty();
	}

	@Test
	void cag3_10_acao_fora_da_tabela_e_409_transicao_invalida_e_nada_muda() {
		long id = marcar(DIA + "T10:00", "Ana Teste").get("id").asLong();
		for (String acao : List.of("aprovar", "atendido", "falta")) {
			var r = post(recepcao, "/compromissos/" + id + "/" + acao, null);
			assertThat(status(r)).as(acao + " em marcado antes do início").isEqualTo(409);
			assertThat(corpo(r).get("codigo").asString()).isEqualTo("transicao_invalida");
			assertThat(corpo(r).get("detail").asString()).isNotBlank();
		}
		agir(id, "cancelar");
		for (String acao : List.of("aprovar", "confirmar", "atendido", "falta")) {
			assertThat(status(post(recepcao, "/compromissos/" + id + "/" + acao, null))).as(acao + " em cancelado").isEqualTo(409);
		}
		var mover = post(recepcao, "/compromissos/" + id + "/mover", "{\"inicio\":\"" + DIA + "T14:00\",\"encaixe\":false}");
		assertThat(status(mover)).isEqualTo(409);
		assertThat(corpo(mover).get("codigo").asString()).isEqualTo("transicao_invalida");
		assertThat(status(post(recepcao, "/compromissos/" + id + "/cancelar", "{\"avisar_contato\":false}"))).isEqualTo(409);
		assertThat(ler(id).get("situacao").asString()).isEqualTo("cancelado");
		assertThat(status(post(recepcao, "/compromissos/999999/confirmar", null))).as("id que não existe").isEqualTo(404);
	}
}
