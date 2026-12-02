package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * O contrato de cada ferramenta (CAG4.5, CAG4.7 a CAG4.9, CAG4.13, CAG4.14): esquema, entradas inválidas, erros de domínio, conversa alheia, portão fechado no meio, prazo, modo
 * sugere e faltosos, sombra e idempotência pela chave do pedido.
 */
class FerramentasDaAgendaTest extends BaseDaAgendaNaIa {

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String SEGUNDA_15H = "2026-10-19T15:00:00-03:00";

	@Autowired
	FerramentasDaAgenda ferramentas;
	@Autowired
	AgendaNaIa agendaNaIa;

	private JsonNode json(String texto) {
		return JSON.readTree(texto);
	}

	private SessaoDaAgenda sessao(long conversaId, String pedidoId, boolean sombra) {
		return agendaNaIa.abrir(numA, conversaId, pedidoId, sombra).orElseThrow();
	}

	private long conversa(String jid) {
		return semearConversa(numA, jid, "c", "ia");
	}

	private Map<String, Object> rodar(SessaoDaAgenda s, String nome, String entrada) {
		return ferramentas.executar(s, nome, json(entrada)).conteudo();
	}

	@Test
	void as_cinco_definicoes_tem_a_ordem_fixa_e_nao_aceitam_campo_a_mais() {
		var definicoes = FerramentasDaAgenda.definicoes();
		assertThat(definicoes).extracting(d -> d.get("name")).containsExactly("agenda_horarios", "agenda_marcar", "agenda_remarcar", "agenda_cancelar",
				"agenda_confirmar");
		for (var d : definicoes) {
			@SuppressWarnings("unchecked")
			var esquema = (Map<String, Object>) d.get("input_schema");
			assertThat(esquema.get("additionalProperties")).isEqualTo(false);
			assertThat(esquema.get("type")).isEqualTo("object");
		}
	}

	@Test
	void entradas_invalidas_viram_argumentos_invalidos_com_is_error() {
		var s = sessao(conversa(CLI), "p-1", false);
		for (var entrada : List.of("{\"servico_id\":\"1\",\"inicio\":\"" + SEGUNDA_15H + "\",\"nome\":\"Ana\"}",
				"{\"servico_id\":1,\"inicio\":\"amanhã\",\"nome\":\"Ana\"}",
				"{\"servico_id\":1,\"inicio\":\"" + SEGUNDA_15H + "\",\"nome\":\"\"}",
				"{\"servico_id\":1,\"inicio\":\"" + SEGUNDA_15H + "\",\"nome\":\"Ana\",\"extra\":1}",
				"{\"servico_id\":1,\"nome\":\"Ana\"}")) {
			var r = ferramentas.executar(s, "agenda_marcar", json(entrada));
			assertThat(r.conteudo()).as(entrada).containsEntry("erro", "argumentos_invalidos");
			assertThat(r.erroDeUso()).isTrue();
		}
		assertThat(rodar(s, "agenda_horarios", "{\"servico_id\":1,\"periodo\":\"madrugada\"}")).containsEntry("erro", "argumentos_invalidos");
		assertThat(rodar(s, "agenda_horarios", "{\"servico_id\":1,\"a_partir_de\":\"19/10\"}")).containsEntry("erro", "argumentos_invalidos");
		assertThat(contarDaAgenda("agenda_compromisso")).isZero();
		assertThat(ferramentas.executar(s, "agenda_outra", json("{}")).conteudo()).containsEntry("erro", "ferramenta_indisponivel");
	}

	@Test
	void horarios_devolve_no_maximo_as_ofertas_e_respeita_periodo_e_servico_nao_marcavel() {
		semearAg("INSERT INTO agenda_servico (id, agenda_id, nome, duracao_min, ia_pode_marcar) VALUES (2, 1, 'Peeling', 30, false)");
		var s = sessao(conversa(CLI), "p-2", false);
		@SuppressWarnings("unchecked")
		var opcoes = (List<Map<String, Object>>) rodar(s, "agenda_horarios", "{\"servico_id\":1,\"a_partir_de\":\"2026-10-19\",\"periodo\":\"tarde\"}")
				.get("opcoes");
		assertThat(opcoes).isNotEmpty().hasSizeLessThanOrEqualTo(3);
		assertThat(opcoes).allSatisfy(o -> assertThat((String) o.get("inicio")).matches("2026-10-\\d\\d" + "T1[2-7]:\\d\\d-03:00"));
		assertThat(rodar(s, "agenda_horarios", "{\"servico_id\":2}")).containsEntry("erro", "servico_nao_marcavel_pela_ia");
		assertThat(rodar(s, "agenda_horarios", "{\"servico_id\":99}")).containsEntry("erro", "nao_encontrado");
	}

	@Test
	void cag4_5_compromisso_de_outra_conversa_e_nao_encontrado_e_nada_muda() {
		long minha = conversa(CLI);
		long outra = conversa(CLI2);
		var dela = sessao(outra, "p-3", false);
		var marcado = rodar(dela, "agenda_marcar", "{\"servico_id\":1,\"inicio\":\"" + SEGUNDA_15H + "\",\"nome\":\"Bia\"}");
		long id = ((Number) marcado.get("compromisso_id")).longValue();
		var minhaSessao = sessao(minha, "p-4", false);
		for (var nome : List.of("agenda_remarcar", "agenda_cancelar", "agenda_confirmar")) {
			String entrada = nome.equals("agenda_remarcar") ? "{\"compromisso_id\":" + id + ",\"novo_inicio\":\"2026-10-20T10:00:00-03:00\"}"
					: "{\"compromisso_id\":" + id + "}";
			assertThat(rodar(minhaSessao, nome, entrada)).as(nome).containsEntry("erro", "nao_encontrado");
		}
		assertThat(rodar(minhaSessao, "agenda_cancelar", "{\"compromisso_id\":999}")).containsEntry("erro", "nao_encontrado");
		assertThat(jdbc.sql("SELECT situacao || '/' || inicio FROM agenda_compromisso WHERE id = ?").param(id).query(String.class).single())
				.startsWith("marcado/");
		assertThat(contarDaAgenda("agenda_evento")).isEqualTo(1);
		assertThat(minhaSessao.bloco()).doesNotContain("Bia");
		assertThat(dela.bloco()).as("o bloco só mostra o que a conversa já tinha ao abrir").doesNotContain("compromisso id");
	}

	@Test
	void cag4_13_com_a_funcao_desligada_entre_a_montagem_e_a_ferramenta_a_escrita_nao_grava() {
		var s = sessao(conversa(CLI), "p-5", false);
		ligarAFuncao(false);
		var r = ferramentas.executar(s, "agenda_marcar", json("{\"servico_id\":1,\"inicio\":\"" + SEGUNDA_15H + "\",\"nome\":\"Ana\"}"));
		assertThat(r.conteudo()).containsEntry("erro", "ferramenta_indisponivel");
		assertThat(r.erroDeUso()).isTrue();
		ligarAFuncao(true);
		assertThat(contarDaAgenda("agenda_compromisso")).isZero();
		semearAg("UPDATE agenda SET modo_ia = 'desligada' WHERE id = 1");
		assertThat(rodar(s, "agenda_horarios", "{\"servico_id\":1}")).as("o modo desligado no meio também fecha").containsEntry("erro",
				"ferramenta_indisponivel");
	}

	@Test
	void cag4_14_fora_do_prazo_remarcar_e_cancelar_devolvem_fora_do_prazo_e_nada_muda() {
		long c = conversa(CLI);
		// hoje (sexta 14:30) + 1 h: dentro das 2 h da IA
		semearAg(
				"INSERT INTO agenda_compromisso (id, agenda_id, servico_id, conversa_id, contato_nome, inicio, fim, situacao, origem, criado_em, atualizado_em) VALUES (7, 1, 1, "
						+ c
						+ ", 'Ana', '2026-10-16T18:30:00Z', '2026-10-16T19:30:00Z', 'marcado', 'ia', now(), now())",
				"INSERT INTO agenda_ocupacao (compromisso_id, recurso_id, periodo) VALUES (7, 1, tstzrange('2026-10-16T18:30:00Z', '2026-10-16T19:30:00Z', '[)'))");
		var s = sessao(c, "p-6", false);
		assertThat(rodar(s, "agenda_remarcar", "{\"compromisso_id\":7,\"novo_inicio\":\"" + SEGUNDA_15H + "\"}")).containsEntry("erro", "fora_do_prazo");
		assertThat(rodar(s, "agenda_cancelar", "{\"compromisso_id\":7}")).containsEntry("erro", "fora_do_prazo");
		assertThat(jdbc.sql("SELECT situacao FROM agenda_compromisso WHERE id = 7").query(String.class).single()).isEqualTo("marcado");
		assertThat(contarDaAgenda("agenda_evento")).isZero();
	}

	@Test
	void remarcar_cancelar_e_confirmar_funcionam_e_repetir_e_inofensivo() {
		long c = conversa(CLI);
		var s = sessao(c, "p-7", false);
		long id = ((Number) rodar(s, "agenda_marcar", "{\"servico_id\":1,\"inicio\":\"" + SEGUNDA_15H + "\",\"nome\":\"Ana\"}").get("compromisso_id"))
				.longValue();
		var igual = rodar(s, "agenda_remarcar", "{\"compromisso_id\":" + id + ",\"novo_inicio\":\"" + SEGUNDA_15H + "\"}");
		assertThat(igual).containsEntry("ok", true);
		assertThat(contarDaAgenda("agenda_evento")).as("remarcar para onde já está não grava evento").isEqualTo(1);
		var remarcado = rodar(s, "agenda_remarcar", "{\"compromisso_id\":" + id + ",\"novo_inicio\":\"2026-10-20T10:00:00-03:00\"}");
		assertThat(remarcado).containsEntry("ok", true);
		assertThat((String) remarcado.get("texto")).isEqualTo("terça, 20/10, às 10:00");
		assertThat(rodar(s, "agenda_confirmar", "{\"compromisso_id\":" + id + "}")).containsEntry("ok", true);
		assertThat(rodar(s, "agenda_cancelar", "{\"compromisso_id\":" + id + "}")).containsEntry("ok", true);
		assertThat(rodar(s, "agenda_remarcar", "{\"compromisso_id\":" + id + ",\"novo_inicio\":\"2026-10-22T10:00:00-03:00\"}")).containsEntry("erro",
				"transicao_invalida");
		long outro = ((Number) rodar(s, "agenda_marcar", "{\"servico_id\":1,\"inicio\":\"" + SEGUNDA_15H + "\",\"nome\":\"Ana\"}").get("compromisso_id"))
				.longValue();
		assertThat(outro).as("o mesmo pedido, a mesma marcação: devolve a que já existe").isEqualTo(id);
		var s2 = sessao(c, "p-8", false);
		long segundo = ((Number) rodar(s2, "agenda_marcar", "{\"servico_id\":1,\"inicio\":\"2026-10-21T10:00:00-03:00\",\"nome\":\"Ana\"}")
				.get("compromisso_id")).longValue();
		assertThat(rodar(s2, "agenda_cancelar", "{\"compromisso_id\":" + segundo + "}")).containsEntry("ok", true);
		assertThat(rodar(s2, "agenda_cancelar", "{\"compromisso_id\":" + segundo + "}")).as("cancelar o já cancelado devolve ok").containsEntry("ok", true);
		assertThat(contarDaAgenda("agenda_evento")).isEqualTo(6);
	}

	@Test
	void uma_marcacao_por_mensagem_do_contato() {
		var s = sessao(conversa(CLI), "p-9", false);
		assertThat(rodar(s, "agenda_marcar", "{\"servico_id\":1,\"inicio\":\"" + SEGUNDA_15H + "\",\"nome\":\"Ana\"}")).containsEntry("ok", true);
		assertThat(rodar(s, "agenda_marcar", "{\"servico_id\":1,\"inicio\":\"2026-10-20T10:00:00-03:00\",\"nome\":\"Ana\"}")).containsEntry("erro",
				"uma_marcacao_por_vez");
		assertThat(contarDaAgenda("agenda_compromisso")).isEqualTo(1);
	}

	@Test
	void cag4_6_em_sugere_nasce_pendente_e_remarcar_ou_cancelar_o_ja_marcado_e_so_a_equipe() {
		semearAg("UPDATE agenda SET modo_ia = 'sugere' WHERE id = 1");
		long c = conversa(CLI);
		var s = sessao(c, "p-10", false);
		assertThat(s.sugere()).isTrue();
		var r = rodar(s, "agenda_marcar", "{\"servico_id\":1,\"inicio\":\"" + SEGUNDA_15H + "\",\"nome\":\"Ana\"}");
		assertThat(r).containsEntry("ok", true).containsEntry("aguardando_equipe", true);
		long id = ((Number) r.get("compromisso_id")).longValue();
		assertThat(jdbc.sql("SELECT situacao || '/' || (pendente_ate IS NOT NULL) FROM agenda_compromisso WHERE id = ?").param(id).query(String.class).single())
				.isEqualTo("pendente/true");
		// o horário sai da oferta
		@SuppressWarnings("unchecked")
		var livres = (List<Map<String, Object>>) rodar(s, "agenda_horarios", "{\"servico_id\":1,\"a_partir_de\":\"2026-10-19\"}").get("opcoes");
		assertThat(livres).extracting(o -> o.get("inicio")).doesNotContain(SEGUNDA_15H);
		// aprovado pela equipe, a IA não mexe mais
		operacoesDaAgenda.aprovar(id, br.com.confirmia.assistente.agenda.Autor.painel(7));
		assertThat(rodar(sessao(c, "p-11", false), "agenda_cancelar", "{\"compromisso_id\":" + id + "}")).containsEntry("erro", "so_a_equipe");
		assertThat(rodar(sessao(c, "p-12", false), "agenda_remarcar", "{\"compromisso_id\":" + id + ",\"novo_inicio\":\"2026-10-20T10:00:00-03:00\"}"))
				.containsEntry("erro", "so_a_equipe");
	}

	@Test
	void cag4_7_faltas_demais_nos_ultimos_12_meses_fazem_nascer_pendente_mesmo_em_marca() {
		long c = conversa(CLI);
		String faltou = "INSERT INTO agenda_compromisso (agenda_id, servico_id, conversa_id, contato_nome, inicio, fim, situacao, origem, criado_em, atualizado_em) VALUES (1, 1, "
				+ c
				+ ", 'Ana', '%s', '%s', 'faltou', 'ia', now(), now())";
		semearAg(faltou.formatted("2026-09-01T13:00:00Z", "2026-09-01T14:00:00Z"));
		assertThat(sessao(c, "p-13", false).sugere()).as("1 falta, limite 2").isFalse();
		semearAg(faltou.formatted("2026-09-02T13:00:00Z", "2026-09-02T14:00:00Z"));
		assertThat(sessao(c, "p-14", false).sugere()).as("2 faltas").isTrue();
		semearAg("DELETE FROM agenda_compromisso", faltou.formatted("2025-01-01T13:00:00Z", "2025-01-01T14:00:00Z"),
				faltou.formatted("2025-01-02T13:00:00Z", "2025-01-02T14:00:00Z"));
		assertThat(sessao(c, "p-15", false).sugere()).as("2 faltas, mas há mais de 12 meses").isFalse();
		semearAg(faltou.formatted("2026-09-01T13:00:00Z", "2026-09-01T14:00:00Z"), faltou.formatted("2026-09-02T13:00:00Z", "2026-09-02T14:00:00Z"),
				"UPDATE agenda SET sugerir_apos_faltas = NULL WHERE id = 1");
		assertThat(sessao(c, "p-16", false).sugere()).as("sem limite configurado, nunca").isFalse();
	}

	@Test
	void cag4_8_sombra_nao_grava_nada_e_devolve_simulado() {
		long c = conversa(CLI);
		var real = sessao(c, "p-17", false);
		long id = ((Number) rodar(real, "agenda_marcar", "{\"servico_id\":1,\"inicio\":\"" + SEGUNDA_15H + "\",\"nome\":\"Ana\"}").get("compromisso_id"))
				.longValue();
		// os efeitos do evento criado (próximo passo e a marca) saem numa thread à parte: espera assentarem antes de medir
		esperarAte(() -> contarDaAgenda("agenda_envio") >= 1 && contarDaAgenda("proximo_passo") >= 1, 15);
		long compromissos = contarDaAgenda("agenda_compromisso");
		long ocupacoes = contarDaAgenda("agenda_ocupacao");
		long eventos = contarDaAgenda("agenda_evento");
		long envios = contarDaAgenda("agenda_envio");
		long passos = contarDaAgenda("proximo_passo");
		var s = sessao(c, "p-18", true);
		var marcar = rodar(s, "agenda_marcar", "{\"servico_id\":1,\"inicio\":\"2026-10-21T10:00:00-03:00\",\"nome\":\"Ana\"}");
		assertThat(marcar).containsEntry("ok", true).containsEntry("simulado", true);
		assertThat((String) marcar.get("texto")).isEqualTo("quarta, 21/10, às 10:00");
		assertThat(rodar(s, "agenda_remarcar", "{\"compromisso_id\":" + id + ",\"novo_inicio\":\"2026-10-22T10:00:00-03:00\"}")).containsEntry("simulado",
				true);
		assertThat(rodar(s, "agenda_confirmar", "{\"compromisso_id\":" + id + "}")).containsEntry("simulado", true);
		assertThat(rodar(s, "agenda_cancelar", "{\"compromisso_id\":" + id + "}")).containsEntry("simulado", true);
		assertThat(rodar(s, "agenda_horarios", "{\"servico_id\":1}")).as("a consulta funciona").containsEntry("ok", true);
		assertThat(List.of(contarDaAgenda("agenda_compromisso"), contarDaAgenda("agenda_ocupacao"), contarDaAgenda("agenda_evento"),
				contarDaAgenda("agenda_envio"),
				contarDaAgenda("proximo_passo"))).containsExactly(compromissos, ocupacoes, eventos, envios, passos);
		assertThat(jdbc.sql("SELECT situacao FROM agenda_compromisso WHERE id = ?").param(id).query(String.class).single()).isEqualTo("marcado");
	}

	@Test
	void cag4_9_o_mesmo_pedido_em_paralelo_da_um_compromisso_e_um_evento() throws Exception {
		long c = conversa(CLI);
		int n = 6;
		var largada = new CountDownLatch(1);
		var pool = Executors.newFixedThreadPool(n);
		var futuros = new ArrayList<java.util.concurrent.Future<Long>>();
		for (int i = 0; i < n; i++) {
			var s = sessao(c, "p-mesmo", false);
			futuros.add(pool.submit(br.com.confirmia.assistente.base.cliente.ContextoDoCliente.propagar(() -> {
				largada.await();
				return ((Number) ferramentas.executar(s, "agenda_marcar", json("{\"servico_id\":1,\"inicio\":\"" + SEGUNDA_15H + "\",\"nome\":\"Ana\"}"))
						.conteudo().get("compromisso_id"))
						.longValue();
			})));
		}
		largada.countDown();
		var ids = new java.util.HashSet<Long>();
		for (var f : futuros) {
			ids.add(f.get());
		}
		pool.shutdown();
		assertThat(ids).hasSize(1);
		assertThat(contarDaAgenda("agenda_compromisso")).isEqualTo(1);
		assertThat(jdbc.sql("SELECT count(*) FROM agenda_evento WHERE tipo = 'criado'").query(Long.class).single()).isEqualTo(1);
		assertThat(PostgresDeTeste.compartilhado()).isNotNull();
	}

	@Test
	void cag4_4_dois_contatos_no_mesmo_horario_um_compromisso_e_o_outro_recebe_horario_ocupado_com_alternativas() throws Exception {
		var a = sessao(conversa(CLI), "p-a", false);
		var b = sessao(conversa(CLI2), "p-b", false);
		var largada = new CountDownLatch(1);
		var pool = Executors.newFixedThreadPool(2);
		var fa = pool.submit(br.com.confirmia.assistente.base.cliente.ContextoDoCliente.propagar(() -> {
			largada.await();
			return rodar(a, "agenda_marcar", "{\"servico_id\":1,\"inicio\":\"" + SEGUNDA_15H + "\",\"nome\":\"Ana\"}");
		}));
		var fb = pool.submit(br.com.confirmia.assistente.base.cliente.ContextoDoCliente.propagar(() -> {
			largada.await();
			return rodar(b, "agenda_marcar", "{\"servico_id\":1,\"inicio\":\"" + SEGUNDA_15H + "\",\"nome\":\"Bia\"}");
		}));
		largada.countDown();
		var ra = fa.get();
		var rb = fb.get();
		pool.shutdown();
		var ok = ra.containsKey("ok") ? ra : rb;
		var ocupado = ra.containsKey("ok") ? rb : ra;
		assertThat(ok).containsEntry("ok", true);
		assertThat(ocupado).containsEntry("erro", "horario_ocupado").containsKey("alternativas").doesNotContainKey("compromisso_id");
		@SuppressWarnings("unchecked")
		var alternativas = (List<Map<String, Object>>) ocupado.get("alternativas");
		assertThat(alternativas).isNotEmpty().extracting(o -> o.get("inicio")).doesNotContain(SEGUNDA_15H);
		assertThat(contarDaAgenda("agenda_compromisso")).isEqualTo(1);
	}
}
