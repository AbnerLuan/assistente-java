package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.atendimento.EmpresaDeTeste.Saida;
import tools.jackson.databind.json.JsonMapper;

/**
 * A spec 12b pelo lado do SOMBRA (CA12.22, CA12.27, CA12.28, CA12.29): o agendador vê a conversa vencida, monta o pedido do contrato,
 * pede ao provedor (a {@link EmpresaDeTeste}, a fixture {@code empresa} do Python) e só grava a sugestão. Portes de
 * test_spec05_endpoint_sombra.py com a troca de preparo da D13 (config pelo ConfigDoAtendimento, a empresa em memória). Os testes do
 * cliente HTTP da empresa (cabeçalhos, retentativa, corpo gotejando, timeout do httpx) ficam com a 13.
 */
@Timeout(240)
class Sombra05Test extends BaseDoAgendador {

	private static final Pattern COM_OFFSET = Pattern.compile("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}[+-]\\d{2}:\\d{2}");
	private static final Pattern UUID_V4 = Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}");
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private Map<String, Object> ultimoPedidoDaEmpresa() {
		return empresa.pedidos().getLast();
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_1_mensagem_gera_um_post_depois_do_agrupamento_e_nada_sai
	@ParameterizedTest
	@ValueSource(strings = {"responder", "nao_responder", "transferir"})
	void ca12_29_mensagem_gera_um_pedido_depois_do_agrupamento_e_nada_sai(String acao) {
		empresa.handler = "transferir".equals(acao)
				? EmpresaDeTeste.resposta(acao, Map.of("mensagem_cliente", "Já te passo para o time"))
				: EmpresaDeTeste.resposta(acao, Map.of());
		ligarSombra();
		cliente("oi, quero ver meu pedido");
		long c = convA();
		assertThat(linhaDe(c).get("responder_em")).isEqualTo("2026-10-16T14:30:08");
		vencer(7);
		assertThat(rodarAgendador()).isZero();
		assertThat(empresa.quantos()).isZero();
		vencer(1);
		assertThat(rodarAgendador()).isEqualTo(1);
		assertThat(empresa.quantos()).isEqualTo(1);
		assertThat(ultimoPedidoDaEmpresa().get("modo")).isEqualTo("sombra");
		var p = pedidoUnico();
		assertThat(p.get("acao")).isEqualTo(acao);
		assertThat(p.get("erro")).isNull();
		assertThat(p.get("concluido_em")).isNotNull();
		assertThat(p.get("modo")).isEqualTo("sombra");
		assertThat(num(p.get("http_status"))).isEqualTo(200);
		assertThat(num(p.get("enviadas"))).isZero();
		assertThat(linhaDe(c).get("responder_em")).isNull();
		vencer(60);
		assertThat(rodarAgendador()).isZero();
		assertThat(empresa.quantos()).isEqualTo(1);
		assertThat(envios()).isEmpty();
		assertThat(presencas()).isEmpty();
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_1_resposta_responder_grava_mensagens
	@Test
	void ca12_29_resposta_responder_grava_as_mensagens_aparadas() throws Exception {
		empresa.handler = EmpresaDeTeste.resposta("responder", Map.of("mensagens", List.of("  Primeira 😀  ", "*Segunda*")));
		ligarSombra();
		cliente("oi");
		vencer();
		rodarAgendador();
		var p = pedidoUnico();
		assertThat(JSON.readValue((String) p.get("mensagens_json"), List.class)).containsExactly("Primeira 😀", "*Segunda*");
		assertThat(p.get("motivo")).isNull();
		assertThat(p.get("mensagem_cliente")).isNull();
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_2_cinco_mensagens_um_pedido
	@Test
	void ca12_27_cinco_mensagens_do_cliente_dao_um_pedido() {
		ligarSombra();
		for (int i = 0; i < 5; i++) {
			cliente("mensagem " + i);
			vencer(1);
		}
		assertThat(rodarAgendador()).isZero();
		vencer(7);
		assertThat(rodarAgendador()).isEqualTo(1);
		assertThat(empresa.quantos()).isEqualTo(1);
		var corpo = ultimoPedidoDaEmpresa();
		var ids = mensagensDaConversa().stream().map(m -> num(m.get("id"))).toList();
		assertThat(corpo.get("novas_a_partir_de")).isEqualTo("m-" + ids.getFirst());
		assertThat(lista(corpo.get("mensagens")).stream().map(m -> m.get("id")).toList())
				.isEqualTo(ids.stream().map(i -> "m-" + i).toList());
		assertThat(lista(corpo.get("mensagens")).getLast().get("texto")).isEqualTo("mensagem 4");
		var p = pedidoUnico();
		assertThat(num(p.get("novas_a_partir_de_id"))).isEqualTo(ids.getFirst());
		assertThat(num(p.get("ultima_msg_cliente_id"))).isEqualTo(ids.getLast());
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_2_novas_a_partir_de_depois_da_resposta_do_atendente
	@Test
	void ca12_22_novas_a_partir_de_e_a_primeira_do_cliente_depois_da_resposta_do_atendente() {
		ligarSombra();
		cliente("primeira dúvida");
		vencer();
		rodarAgendador();
		atendente("Oi! Pode falar");
		for (int i = 0; i < 5; i++) {
			cliente("nova " + i);
		}
		vencer();
		assertThat(rodarAgendador()).isEqualTo(1);
		var corpo = ultimoPedidoDaEmpresa();
		var primeiraNova = mensagensDaConversa().stream().filter(m -> ((String) m.get("conteudo")).endsWith("nova 0")).findFirst()
				.orElseThrow();
		assertThat(corpo.get("novas_a_partir_de")).isEqualTo("m-" + num(primeiraNova.get("id")));
		var autores = new ArrayList<>(List.of("cliente", "atendente"));
		autores.addAll(List.of("cliente", "cliente", "cliente", "cliente", "cliente"));
		assertThat(lista(corpo.get("mensagens")).stream().map(m -> m.get("autor")).toList()).isEqualTo(autores);
		assertThat(pedidos()).hasSize(2);
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_3_request_segue_o_contrato
	@Test
	void ca12_22_o_pedido_segue_o_contrato_autores_tipos_offset_e_contexto() {
		PonteDasFalsas.transcritorDevolver("é o pedido da semana passada");
		ligarSombra();
		postar("atend-a", msg(CLI).texto("Olá 😀, ação\nsegunda linha").push("Maria Silva"));
		esperarMensagens(numA, CLI, 1);
		long cId = convA();
		inserirMensagem(CLI, "assistant", "Resposta antiga da IA", numA, null);
		postar("atend-a", msg(CLI).deMim().texto("Oi Maria, um instante").push("Atendente Zé"));
		postar("atend-a", msg(CLI).deMim().imagem("segue o boleto", "image/jpeg").push("Atendente Zé"));
		esperarMensagens(numA, CLI, 4);
		postar("atend-a", msg(CLI).texto("[áudio] não é áudio de verdade").push("Maria Silva"));
		postar("atend-a", msg(CLI).audio(10).push("Maria Silva"));
		postar("atend-a", msg(CLI).audioSemDuracao().push("Maria Silva"));
		esperarMensagens(numA, CLI, 7);
		postar("atend-a", msg(CLI).imagem("foto do produto", "image/jpeg").push("Maria Silva"));
		postar("atend-a", msg(CLI).cru(Map.of("documentMessage", Map.of()), "documentMessage").push("Maria Silva"));
		postar("atend-a", msg(CLI).cru(Map.of("stickerMessage", Map.of()), "stickerMessage").push("Maria Silva"));
		esperarMensagens(numA, CLI, 10);
		vencer();
		assertThat(rodarAgendador()).isEqualTo(1);
		var corpo = ultimoPedidoDaEmpresa();
		var p = pedidoUnico();
		assertThat(corpo.get("versao")).isEqualTo(1);
		assertThat(corpo.get("pedido_id")).isEqualTo(p.get("pedido_id"));
		assertThat((String) corpo.get("pedido_id")).matches(UUID_V4);
		assertThat(corpo.get("modo")).isEqualTo("sombra");
		assertThat((String) corpo.get("enviado_em")).matches(COM_OFFSET);
		assertThat(corpo.get("conversa")).isEqualTo(Map.of("id", "c-" + cId, "canal", "whatsapp"));
		assertThat(corpo.get("atendente")).isEqualTo(Map.of("numero_id", "n-" + numA, "nome", "João - Vendas", "telefone", A_TEL));
		assertThat(corpo.get("cliente")).isEqualTo(Map.of("telefone", CLI_TEL, "nome_whatsapp", "Maria Silva"));
		assertThat(corpo.get("contexto")).isEqualTo(Map.of("dentro_do_horario", false, "fuso", "America/Sao_Paulo"));
		var banco = mensagensDaConversa();
		var esperado = List.of(List.of("cliente", "texto", "Olá 😀, ação\nsegunda linha"), List.of("ia", "texto", "Resposta antiga da IA"),
				List.of("atendente", "texto", "Oi Maria, um instante"), List.of("atendente", "imagem", "segue o boleto"),
				List.of("cliente", "texto", "[áudio] não é áudio de verdade"), List.of("cliente", "audio", "é o pedido da semana passada"),
				List.of("cliente", "audio", ""), List.of("cliente", "imagem", "foto do produto"), List.of("cliente", "midia", ""),
				List.of("cliente", "midia", ""));
		var mensagens = lista(corpo.get("mensagens"));
		assertThat(mensagens.stream().map(m -> List.of(m.get("autor"), m.get("tipo"), m.get("texto"))).toList()).isEqualTo(esperado);
		assertThat(mensagens.stream().map(m -> m.get("id")).toList()).isEqualTo(banco.stream().map(m -> "m-" + num(m.get("id"))).toList());
		for (var m : mensagens) {
			assertThat((String) m.get("enviada_em")).matches(COM_OFFSET);
			assertThat(m.keySet()).containsExactlyInAnyOrder("id", "autor", "tipo", "texto", "enviada_em");
			assertThat((String) m.get("texto")).doesNotContainPattern("\\d{2}/\\d{2}/\\d{4} \\d{2}:\\d{2}\\]");
		}
		assertThat(corpo.get("novas_a_partir_de")).isEqualTo("m-" + num(banco.get(4).get("id")));
		assertThat(mensagens.getFirst().get("enviada_em")).isEqualTo(((String) banco.getFirst().get("criado_em")) + "-03:00");
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_3_sem_credencial_nao_manda_cabecalho_e_sem_nome_nem_telefone
	@Test
	void ca12_22_numero_sem_apelido_nem_telefone_e_cliente_sem_nome_so_levam_o_que_tem() {
		jdbc.sql("UPDATE numero SET apelido = '', telefone = NULL WHERE id = ?").param(numA).update();
		// O canal real grava o ownerJid da Evolution em numero.telefone (canal.py:369); o fake do Python não grava. Aqui o fetch não lista
		// a instância, para o telefone seguir nulo até o pedido.
		evo.fetchVazio(true);
		ligarSombra();
		postar("atend-a", msg(CLI).texto("oi").push(""));
		esperarMensagens(numA, CLI, 1);
		vencer();
		rodarAgendador();
		var corpo = ultimoPedidoDaEmpresa();
		assertThat(corpo.get("atendente")).isEqualTo(Map.of("numero_id", "n-" + numA));
		assertThat(corpo.get("cliente")).isEqualTo(Map.of("telefone", CLI_TEL));
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_3_nome_whatsapp_cai_para_o_nome_da_conversa
	@Test
	void ca12_22_nome_whatsapp_cai_para_o_apelido_da_conversa() {
		ligarSombra();
		atendente("Oi, aqui é da loja");
		jdbc.sql("UPDATE conversa SET apelido = 'Cliente VIP' WHERE id = ?").param(convA()).update();
		postar("atend-a", msg(CLI).texto("oi").push(""));
		esperarMensagens(numA, CLI, 2);
		vencer();
		rodarAgendador();
		assertThat(mapa(empresa.pedidos().getFirst().get("cliente")).get("nome_whatsapp")).isEqualTo("Cliente VIP");
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_4_quarenta_mensagens_vao_as_30_mais_recentes
	@Test
	void ca12_22_quarenta_mensagens_vao_as_30_mais_recentes_ate_a_pedida() {
		ligarSombra();
		cliente("primeira");
		vencer();
		rodarAgendador();
		for (int i = 0; i < 39; i++) {
			inserirMensagem(CLI, i % 2 == 0 ? "user" : "atendente", "msg " + i, numA, null);
		}
		var banco = mensagensDaConversa();
		assertThat(banco).hasSize(40);
		assertThat(banco.getLast().get("papel")).isEqualTo("user");
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = ?").param(agora()).update();
		assertThat(rodarAgendador()).isEqualTo(1);
		var corpo = ultimoPedidoDaEmpresa();
		assertThat(lista(corpo.get("mensagens")).stream().map(m -> m.get("id")).toList())
				.isEqualTo(banco.subList(10, 40).stream().map(m -> "m-" + num(m.get("id"))).toList());
		assertThat(lista(corpo.get("mensagens")).getLast().get("autor")).isEqualTo("cliente");
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_4_mais_de_24h_ficam_fora_menos_as_que_pedem_resposta
	@Test
	void ca12_22_as_anteriores_com_mais_de_24h_saem_e_as_novas_ficam_sempre() {
		ligarSombra();
		cliente("abre a conversa");
		vencer();
		rodarAgendador();
		long primeira = num(mensagensDaConversa().getFirst().get("id"));
		long velha = inserirMensagem(CLI, "user", "velha", numA, agoraMais(-30 * 3600));
		long respostaVelha = inserirMensagem(CLI, "atendente", "resposta velha", numA, agoraMais(-26 * 3600));
		long pede1 = inserirMensagem(CLI, "user", "ninguém respondeu", numA, agoraMais(-25 * 3600));
		long recente = inserirMensagem(CLI, "atendente", "quase 24h", numA, agoraMais(-(23 * 3600 + 59 * 60)));
		long pede2 = inserirMensagem(CLI, "user", "ainda esperando", numA, agoraMais(-25 * 3600));
		long pede3 = inserirMensagem(CLI, "user", "e agora?", numA, agoraMais(0));
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = ?").param(agora()).update();
		assertThat(rodarAgendador()).isEqualTo(1);
		var corpo = ultimoPedidoDaEmpresa();
		var enviados = lista(corpo.get("mensagens")).stream().map(m -> (String) m.get("id")).toList();
		assertThat(enviados).doesNotContain("m-" + velha, "m-" + respostaVelha, "m-" + pede1);
		assertThat(enviados).containsExactly("m-" + primeira, "m-" + recente, "m-" + pede2, "m-" + pede3);
		assertThat(corpo.get("novas_a_partir_de")).isEqualTo("m-" + pede2);
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_4_todas_antigas_sem_resposta_vao
	@Test
	void ca12_22_todas_antigas_sem_resposta_do_atendente_vao_inteiras() {
		ligarSombra();
		cliente("x");
		jdbc.sql("DELETE FROM mensagem WHERE conversa_id = ?").param(convA()).update();
		var ids = new ArrayList<Long>();
		for (int i = 0; i < 3; i++) {
			ids.add(inserirMensagem(CLI, "user", "antiga " + i, numA, agoraMais(-(48 - i) * 3600L)));
		}
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = ?").param(agora()).update();
		rodarAgendador();
		var corpo = ultimoPedidoDaEmpresa();
		assertThat(lista(corpo.get("mensagens")).stream().map(m -> m.get("id")).toList())
				.isEqualTo(ids.stream().map(i -> "m-" + i).toList());
		assertThat(corpo.get("novas_a_partir_de")).isEqualTo("m-" + ids.getFirst());
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_4_janela_termina_no_cliente_mesmo_com_o_atendente_ja_respondendo
	@Test
	void ca12_22_a_janela_termina_na_mensagem_do_cliente_mesmo_com_o_atendente_ja_respondendo() {
		ligarSombra();
		cliente("preciso de ajuda");
		atendente("Claro, me diga");
		atendente("Estou aqui");
		vencer();
		assertThat(rodarAgendador()).isEqualTo(1);
		assertThat(lista(empresa.pedidos().getFirst().get("mensagens")).stream().map(m -> m.get("autor")).toList())
				.containsExactly("cliente");
		assertThat(num(pedidoUnico().get("ultima_msg_cliente_id"))).isEqualTo(num(mensagensDaConversa().getFirst().get("id")));
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_5_mesmo_cliente_em_dois_numeros_dois_pedidos_isolados
	@Test
	void ca12_22_mesmo_cliente_em_dois_numeros_da_dois_pedidos_isolados_por_conversa() {
		ligar(numA, "sombra");
		ligar(numB, "sombra");
		clienteEm("atend-a", numA, CLI, "falando com o João");
		clienteEm("atend-b", numB, CLI, "falando com a Maria");
		clienteEm("atend-a", numA, CLI2, "outro cliente no João");
		vencer();
		assertThat(rodarAgendador()).isEqualTo(3);
		var corpos = new LinkedHashMap<String, Map<String, Object>>();
		empresa.pedidos().forEach(c -> corpos.put((String) mapa(c.get("conversa")).get("id"), c));
		long ca = conversaId(numA, CLI);
		long cb = conversaId(numB, CLI);
		long c2 = conversaId(numA, CLI2);
		assertThat(corpos.keySet()).containsExactlyInAnyOrder("c-" + ca, "c-" + cb, "c-" + c2);
		long[][] pares = {{ca, numA}, {cb, numB}, {c2, numA}};
		for (long[] par : pares) {
			var corpo = corpos.get("c-" + par[0]);
			assertThat(mapa(corpo.get("atendente")).get("numero_id")).isEqualTo("n-" + par[1]);
			var dela = jdbc.sql("SELECT id FROM mensagem WHERE conversa_id = ?").param(par[0]).query(Long.class).list().stream()
					.map(i -> "m-" + i).toList();
			assertThat(lista(corpo.get("mensagens")).stream().map(m -> (String) m.get("id")).toList()).isSubsetOf(dela);
		}
		assertThat(lista(corpos.get("c-" + ca).get("mensagens")).getFirst().get("texto")).isEqualTo("falando com o João");
		assertThat(lista(corpos.get("c-" + cb).get("mensagens")).getFirst().get("texto")).isEqualTo("falando com a Maria");
		assertThat(corpos.values().stream().map(c -> c.get("pedido_id")).distinct().count()).isEqualTo(3);
	}

	// --- falhas do provedor (test_ca05_6): o agendador grava o erro e nunca repete ---

	private record Falha(String nome, Function<Map<String, Object>, Saida> handler, String erro, Integer status) {
	}

	static Stream<Arguments> falhas() {
		var l = new ArrayList<Falha>();
		l.add(new Falha("401", EmpresaDeTeste.erro("http_4xx", 401), "http_4xx", 401));
		l.add(new Falha("404", EmpresaDeTeste.erro("http_4xx", 404), "http_4xx", 404));
		l.add(new Falha("500", EmpresaDeTeste.erro("http_5xx", 500), "http_5xx", 500));
		l.add(new Falha("503", EmpresaDeTeste.erro("http_5xx", 503), "http_5xx", 503));
		l.add(new Falha("204", EmpresaDeTeste.erro("http_inesperado", 204), "http_inesperado", 204));
		l.add(new Falha("302", EmpresaDeTeste.erro("http_inesperado", 302), "http_inesperado", 302));
		l.add(new Falha("timeout", EmpresaDeTeste.erro("timeout", null), "timeout", null));
		l.add(new Falha("conexao_recusada", EmpresaDeTeste.erro("conexao", null), "conexao", null));
		l.add(new Falha("corpo_grande", EmpresaDeTeste.erro("resposta_grande", 200), "resposta_grande", 200));
		l.add(new Falha("json_truncado", EmpresaDeTeste.corpoBruto("{\"pedido_id\": \"PID\", \"acao\": \"respon"), "json_invalido", 200));
		l.add(new Falha("nao_json", EmpresaDeTeste.corpoBruto("<html>erro</html>"), "json_invalido", 200));
		l.add(new Falha("vazio", EmpresaDeTeste.corpoBruto(""), "json_invalido", 200));
		l.add(new Falha("lista", EmpresaDeTeste.corpoBruto("[{\"pedido_id\": \"PID\", \"acao\": \"responder\", \"mensagens\": [\"oi\"]}]"),
				"json_invalido", 200));
		l.add(new Falha("string", EmpresaDeTeste.corpoBruto("\"PID\""), "json_invalido", 200));
		l.add(new Falha("acao_maiuscula", EmpresaDeTeste.resposta("RESPONDER", Map.of()), "fora_do_contrato", 200));
		l.add(new Falha("acao_desconhecida", EmpresaDeTeste.resposta("responder_depois", Map.of()), "fora_do_contrato", 200));
		l.add(new Falha("acao_ausente", EmpresaDeTeste.corpoBruto("{\"pedido_id\": \"PID\"}"), "fora_do_contrato", 200));
		l.add(new Falha("acao_lista", EmpresaDeTeste.corpoBruto("{\"pedido_id\": \"PID\", \"acao\": [\"responder\"]}"), "fora_do_contrato", 200));
		l.add(new Falha("pedido_id_diferente", p -> Saida.corpo("{\"pedido_id\": \"outro\", \"acao\": \"nao_responder\"}"),
				"pedido_id_diferente", 200));
		l.add(new Falha("pedido_id_ausente", p -> Saida.corpo("{\"acao\": \"nao_responder\"}"), "pedido_id_diferente", 200));
		l.add(new Falha("mensagens_ausentes", EmpresaDeTeste.corpoBruto("{\"pedido_id\": \"PID\", \"acao\": \"responder\"}"),
				"fora_do_contrato", 200));
		l.add(new Falha("mensagens_vazia", EmpresaDeTeste.resposta("responder", Map.of("mensagens", List.of())), "fora_do_contrato", 200));
		l.add(new Falha("mensagens_4", EmpresaDeTeste.resposta("responder", Map.of("mensagens", List.of("a", "b", "c", "d"))),
				"fora_do_contrato", 200));
		l.add(new Falha("mensagens_texto", EmpresaDeTeste.resposta("responder", Map.of("mensagens", "oi")), "fora_do_contrato", 200));
		l.add(new Falha("item_numero", EmpresaDeTeste.resposta("responder", Map.of("mensagens", List.of("oi", 3))), "fora_do_contrato", 200));
		l.add(new Falha("item_espacos", EmpresaDeTeste.resposta("responder", Map.of("mensagens", List.of("oi", "  \n "))),
				"fora_do_contrato", 200));
		l.add(new Falha("item_10001", EmpresaDeTeste.resposta("responder", Map.of("mensagens", List.of("x".repeat(10001)))),
				"fora_do_contrato", 200));
		l.add(new Falha("item_surrogate",
				EmpresaDeTeste.corpoBruto("{\"pedido_id\": \"PID\", \"acao\": \"responder\", \"mensagens\": [\"\\ud800\"]}"),
				"fora_do_contrato", 200));
		return l.stream().map(f -> Arguments.of(f.nome(), f.handler(), f.erro(), f.status()));
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_6_falhas_viram_erro_sem_excecao_e_sem_nova_tentativa
	@ParameterizedTest(name = "{0}")
	@MethodSource("falhas")
	void ca12_29_falhas_do_provedor_viram_erro_no_pedido_sem_excecao_e_sem_nova_tentativa(String nome,
			Function<Map<String, Object>, Saida> handler, String erro, Integer status) {
		empresa.handler = handler;
		ligarSombra();
		cliente("oi");
		vencer();
		assertThat(rodarAgendador()).isEqualTo(1);
		var p = pedidoUnico();
		assertThat(p.get("concluido_em")).isNotNull();
		assertThat(p.get("acao")).isNull();
		assertThat(p.get("mensagens_json")).isNull();
		assertThat(p.get("erro")).isEqualTo(erro);
		assertThat(p.get("http_status") == null ? null : num(p.get("http_status"))).isEqualTo(status == null ? null : status.longValue());
		assertThat(p.get("duracao_ms")).isNotNull();
		assertThat(num(p.get("duracao_ms"))).isGreaterThanOrEqualTo(0);
		assertThat(empresa.quantos()).isEqualTo(1);
		assertThat(empresa.pedidos().getFirst().get("pedido_id")).isEqualTo(p.get("pedido_id"));
		vencer(60);
		assertThat(rodarAgendador()).isZero();
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = ?").param(agora()).update();
		assertThat(rodarAgendador()).isEqualTo(1);
		assertThat(empresa.quantos()).isEqualTo(1);
		assertThat(pedidos()).hasSize(1);
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_6_endpoint_lento_resolve_depois
	@Test
	void ca12_29_provedor_lento_resolve_depois_e_a_duracao_e_a_do_monotonico() {
		empresa.handler = p -> {
			relogio.monotonico().avancar(Duration.ofMillis(200));
			return EmpresaDeTeste.resposta("nao_responder", Map.of()).apply(p);
		};
		ligarSombra();
		cliente("oi");
		vencer();
		rodarAgendador();
		var p = pedidoUnico();
		assertThat(p.get("acao")).isEqualTo("nao_responder");
		assertThat(num(p.get("duracao_ms"))).isGreaterThanOrEqualTo(150);
	}

	// port: test_spec05_endpoint_sombra.py::test_tolerancias_campos_a_mais_motivo_e_mensagem_cliente
	@Test
	void ca12_23_tolerancias_campos_a_mais_motivo_e_mensagem_cliente_pelo_agendador() {
		ligarSombra();
		record Caso(Map<String, Object> campos, String acao, String motivo, String mensagemCliente) {
		}
		var casos = List.of(new Caso(Map.of("acao", "nao_responder", "extra", Map.of("x", 1)), "nao_responder", "(sem motivo)", null),
				new Caso(Map.of("acao", "nao_responder", "motivo", 42), "nao_responder", "(sem motivo)", null),
				new Caso(Map.of("acao", "nao_responder", "motivo", "   "), "nao_responder", "(sem motivo)", null),
				new Caso(Map.of("acao", "transferir", "motivo", "linha 1\nlinha 2\r\nlinha 3" + "y".repeat(300), "mensagem_cliente",
						"Já te passo ✨"), "transferir", null, "Já te passo ✨"),
				new Caso(Map.of("acao", "transferir", "motivo", "m", "mensagem_cliente", "z".repeat(10001)), "transferir", "m", null),
				new Caso(Map.of("acao", "transferir", "motivo", "m", "mensagem_cliente", ""), "transferir", "m", null),
				new Caso(Map.of("acao", "transferir", "motivo", "m", "mensagem_cliente", List.of("x")), "transferir", "m", null),
				new Caso(Map.of("acao", "nao_responder", "motivo", "m", "mensagem_cliente", "ignorada fora do transferir"), "nao_responder",
						"m", null),
				new Caso(Map.of("acao", "responder", "mensagens", List.of("x".repeat(1000)), "motivo", "não usado"), "responder", null, null));
		for (int i = 0; i < casos.size(); i++) {
			var caso = casos.get(i);
			empresa.handler = p -> {
				var corpo = new LinkedHashMap<String, Object>();
				corpo.put("pedido_id", p.get("pedido_id"));
				corpo.putAll(caso.campos());
				return Saida.corpo(JSON.writeValueAsString(corpo));
			};
			cliente("pergunta " + i);
			vencer();
			assertThat(rodarAgendador()).isEqualTo(1);
			var p = pedidos().getLast();
			assertThat(p.get("erro")).as(caso.campos().toString()).isNull();
			assertThat(p.get("acao")).isEqualTo(caso.acao());
			if (caso.motivo() != null) {
				assertThat(p.get("motivo")).isEqualTo(caso.motivo());
			}
			assertThat(p.get("mensagem_cliente")).isEqualTo(caso.mensagemCliente());
		}
		String longo = (String) pedidos().get(3).get("motivo");
		assertThat(longo).doesNotContain("\n").doesNotContain("\r").hasSize(200).startsWith("linha 1 linha 2 linha 3");
		assertThat(log.tem("WARNING", "mensagem_cliente")).isTrue();
		assertThat(log.tudo()).doesNotContain("z".repeat(50));
	}

	// port: test_spec05_endpoint_sombra.py::test_excecao_inesperada_conclui_com_erro_interno, test_excecao_dentro_do_cliente_http_vira_interno
	@Test
	void ca12_26_excecao_do_provedor_conclui_o_pedido_com_erro_interno_e_loga_so_o_tipo() {
		empresa.handler = p -> Saida.explode(new IllegalStateException("bug com MEU-CPF-123.456.789-00"));
		ligarSombra();
		cliente("oi");
		vencer();
		rodarAgendador();
		var p = pedidoUnico();
		assertThat(p.get("erro")).isEqualTo("interno");
		assertThat(p.get("concluido_em")).isNotNull();
		assertThat(p.get("acao")).isNull();
		assertThat(log.tem("ERROR", "Atendimento: falha inesperada no provedor empresa, pedido " + p.get("pedido_id")
				+ " (IllegalStateException)")).isTrue();
		assertThat(log.tudo()).doesNotContain("MEU-CPF");
	}

	// port: test_spec05_endpoint_sombra.py::test_conversa_apagada_no_meio_do_pedido
	@Test
	void ca12_29_conversa_apagada_no_meio_do_pedido_descarta_o_resultado_com_warning() {
		ligarSombra();
		cliente("oi");
		long c = convA();
		empresa.handler = p -> {
			jdbc.sql("DELETE FROM conversa WHERE id = ?").param(c).update();
			return EmpresaDeTeste.resposta("nao_responder", Map.of()).apply(p);
		};
		vencer();
		assertThat(rodarAgendador()).isEqualTo(1);
		assertThat(pedidos()).isEmpty();
		assertThat(log.tem("WARNING", "não está mais em aberto")).isTrue();
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_7_atendente_processado_enquanto_o_endpoint_esta_pendente
	@Test
	void ca12_34_atendente_e_processado_enquanto_o_provedor_esta_pendente_e_o_lock_fica_livre() {
		ligarSombra();
		cliente("oi, preciso de ajuda");
		vencer();
		empresa.pendurar();
		empresa.handler = EmpresaDeTeste.resposta("responder", Map.of("mensagens", List.of("sugestão da empresa")));
		List<Thread> tarefas = agendador.ciclo();
		assertThat(tarefas).hasSize(1);
		assertThat(empresa.aguardarEntradas(1)).isTrue();
		assertThat(locks.ocupado(numA, CLI)).isFalse();
		postar("atend-a", msg(CLI).deMim().texto("Oi! Já vejo").push("Atendente Zé"));
		esperarMensagens(numA, CLI, 2);
		var p = pedidoUnico();
		assertThat(p.get("concluido_em")).isNull();
		assertThat(p.get("resposta_atendente")).isEqualTo("Oi! Já vejo");
		empresa.liberar();
		esperar(tarefas);
		p = pedidoUnico();
		assertThat(p.get("acao")).isEqualTo("responder");
		assertThat(p.get("resposta_atendente")).isEqualTo("Oi! Já vejo");
		assertThat(papeis(numA, CLI)).containsExactly("user", "atendente");
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_8_mensagem_nova_durante_o_pedido_espera_ele_concluir
	@Test
	void ca12_27_mensagem_nova_durante_o_pedido_espera_ele_concluir_e_sai_um_pedido_novo() {
		ligarSombra();
		cliente("primeira");
		vencer();
		empresa.pendurar();
		empresa.handler = EmpresaDeTeste.resposta("nao_responder", Map.of());
		List<Thread> tarefas = agendador.ciclo();
		assertThat(empresa.aguardarEntradas(1)).isTrue();
		postar("atend-a", msg(CLI).texto("segunda, durante o pedido"));
		esperarMensagens(numA, CLI, 2);
		vencer(30);
		long c = convA();
		assertThat(linhaDe(c).get("responder_em")).isNotNull();
		assertThat(agendador.ciclo()).isEmpty();
		estadoDoAgendador.zerar();
		assertThat(agendador.ciclo()).as("o ux_pedido_em_aberto e o NOT EXISTS seguram mesmo sem o estado em memória").isEmpty();
		org.junit.jupiter.api.Assertions.assertThrows(Exception.class,
				() -> jdbc.sql("INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, iniciado_em) VALUES ('x', ?, 'sombra', ?)")
						.params(c, agora()).update());
		assertThat(empresa.entradas()).isEqualTo(1);
		empresa.liberar();
		esperar(tarefas);
		// O handler só é lido depois da espera do pedido pendurado: a troca vai depois de ele concluir (no Python o primeiro já o capturou).
		empresa.handler = EmpresaDeTeste.resposta("responder", Map.of());
		var segunda = agendador.ciclo();
		assertThat(segunda).hasSize(1);
		esperar(segunda);
		var ps = pedidos();
		assertThat(ps).hasSize(2);
		assertThat(ps.get(0).get("acao")).isEqualTo("nao_responder");
		assertThat(ps.get(1).get("acao")).isEqualTo("responder");
		assertThat(ps.get(0).get("pedido_id")).isNotEqualTo(ps.get(1).get("pedido_id"));
		var corpos = empresa.pedidos();
		assertThat(lista(corpos.get(1).get("mensagens")).stream().map(m -> m.get("texto")).toList())
				.containsExactly("primeira", "segunda, durante o pedido");
		assertThat(corpos.get(1).get("novas_a_partir_de")).isEqualTo(corpos.get(0).get("novas_a_partir_de"));
		assertThat(num(ps.get(1).get("ultima_msg_cliente_id"))).isEqualTo(num(mensagensDaConversa().getLast().get("id")));
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_9_resposta_do_atendente_preenche_o_pedido
	@Test
	void ca12_29_resposta_do_atendente_em_ate_30_min_preenche_o_pedido_sombra() {
		ligarSombra();
		cliente("qual o prazo?");
		vencer();
		rodarAgendador();
		relogio.avancar(Duration.ofMinutes(5));
		atendente("O prazo é de 5 dias úteis 📦");
		atendente("Mais alguma coisa?");
		var p = pedidoUnico();
		assertThat(p.get("resposta_atendente")).isEqualTo("O prazo é de 5 dias úteis 📦");
		assertThat(p.get("respondida_em")).isEqualTo(agora());
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_9_midia_do_atendente_com_marcador
	@Test
	void ca12_29_midia_do_atendente_entra_com_o_marcador() {
		ligarSombra();
		cliente("manda a foto");
		vencer();
		rodarAgendador();
		postar("atend-a", msg(CLI).deMim().imagem("aqui", "image/png").push("Atendente Zé"));
		esperarMensagens(numA, CLI, 2);
		assertThat(pedidos().getFirst().get("resposta_atendente")).isEqualTo("[imagem] aqui");
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_9_depois_de_30_min_nao_liga
	@Test
	void ca12_29_depois_de_30_min_a_mensagem_do_atendente_nao_liga_ao_pedido() {
		ligarSombra();
		cliente("oi");
		vencer();
		rodarAgendador();
		relogio.avancar(Duration.ofMinutes(31));
		atendente("Desculpe a demora");
		var p = pedidos().getFirst();
		assertThat(p.get("resposta_atendente")).isNull();
		assertThat(p.get("respondida_em")).isNull();
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_9_so_o_pedido_mais_recente_recebe
	@Test
	void ca12_29_so_o_pedido_mais_recente_recebe_a_resposta_do_atendente() {
		ligarSombra();
		cliente("primeira");
		vencer();
		rodarAgendador();
		atendente("resposta 1");
		cliente("segunda");
		vencer();
		rodarAgendador();
		atendente("resposta 2");
		atendente("resposta 3");
		var ps = pedidos();
		assertThat(ps.get(0).get("resposta_atendente")).isEqualTo("resposta 1");
		assertThat(ps.get(1).get("resposta_atendente")).isEqualTo("resposta 2");
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_9_sem_pedido_nada_acontece
	@Test
	void ca12_29_sem_pedido_a_mensagem_do_atendente_nao_cria_nada() {
		atendenteDiz("olá");
		aquietarAtendimento();
		assertThat(pedidos()).isEmpty();
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_11_silenciada_nao_gera_pedido
	@Test
	void ca12_28_sombra_silenciada_por_bloqueio_nao_gera_pedido() {
		ligarSombra();
		bloqueios.bloquear(numA, CLI, "colega");
		cliente("oi");
		long c = convA();
		assertThat(linhaDe(c).get("estado")).isEqualTo("silenciada");
		assertThat(linhaDe(c).get("responder_em")).isNull();
		vencer();
		assertThat(rodarAgendador()).isZero();
		assertThat(empresa.quantos()).isZero();
		assertThat(pedidos()).isEmpty();
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_11_silenciada_depois_de_agendar_descarta_no_passo_1
	@Test
	void ca12_28_silenciada_depois_de_agendar_zera_o_responder_em_no_passo_1_sem_pedido() {
		ligarSombra();
		cliente("oi");
		long c = convA();
		estado.mudarEstado(c, "silenciada", "painel");
		vencer();
		assertThat(rodarAgendador()).isEqualTo(1);
		assertThat(empresa.quantos()).isZero();
		assertThat(pedidos()).isEmpty();
		assertThat(linhaDe(c).get("responder_em")).isNull();
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_11_desligado_nao_gera_pedido
	@Test
	void ca12_28_desligado_nao_agenda_nem_gera_pedido() {
		cliente("oi");
		assertThat(linhaDe(convA()).get("responder_em")).isNull();
		vencer();
		assertThat(rodarAgendador()).isZero();
		assertThat(empresa.quantos()).isZero();
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_11_modo_trocado_para_desligado_com_conversa_agendada
	@Test
	void ca12_28_modo_trocado_para_desligado_com_conversa_agendada_zera_e_loga_sem_pedido() {
		ligarSombra();
		cliente("oi");
		long c = convA();
		config(numA, "modo", "desligado");
		vencer();
		assertThat(rodarAgendador()).isEqualTo(1);
		assertThat(empresa.quantos()).isZero();
		assertThat(pedidos()).isEmpty();
		assertThat(linhaDe(c).get("responder_em")).isNull();
		assertThat(log.tem("INFO", "Atendimento: pedido da conversa " + c + " descartado (modo desligado)")).isTrue();
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_11_estado_humano_nao_impede_no_sombra
	@Test
	void ca12_28_estado_humano_nao_impede_o_pedido_no_sombra() {
		ligarSombra();
		atendente("Oi, aqui é o Zé da loja");
		cliente("oi Zé");
		assertThat(linhaDe(convA()).get("estado")).isEqualTo("humano");
		vencer();
		assertThat(rodarAgendador()).isEqualTo(1);
		assertThat(empresa.quantos()).isEqualTo(1);
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_11_endpoint_removido_com_numero_em_sombra
	@Test
	void ca12_28_sem_provedor_configurado_nada_e_pedido_e_o_aviso_sai_uma_vez_por_numero() {
		empresa.configurado = false;
		config(numA, "modo", "sombra");
		config(numB, "modo", "sombra");
		cliente("oi");
		cliente("de novo");
		clienteEm("atend-b", numB, CLI, "oi");
		long c = convA();
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = ? WHERE conversa_id = ?").params(agora(), c).update();
		vencer();
		assertThat(rodarAgendador()).isEqualTo(1);
		vencer(10);
		long avisos = log.quantos("WARNING", "o endpoint da empresa não está configurado (ATENDIMENTO_LLM_URL): nenhum pedido é feito");
		assertThat(avisos).isEqualTo(2);
		assertThat(linhaDe(c).get("responder_em")).isNull();
		assertThat(pedidos()).isEmpty();
		assertThat(empresa.entradas()).isZero();
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_12_pedido_em_aberto_vira_interrompido_e_sai_um_novo
	@Test
	void ca12_35_pedido_sombra_em_aberto_vira_interrompido_e_sai_um_novo() {
		ligarSombra();
		cliente("oi");
		long c = convA();
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = NULL WHERE conversa_id = ?").param(c).update();
		long ultima = num(mensagensDaConversa().getLast().get("id"));
		semearPedidoAberto(c, ultima, "pedido-interrompido", "sombra");
		relogio.avancar(Duration.ofSeconds(30));
		assertThat(agendador.recuperarInterrompidos()).isEqualTo(1);
		var velho = pedidos().getFirst();
		assertThat(velho.get("erro")).isEqualTo("interrompido");
		assertThat(velho.get("concluido_em")).isEqualTo(agora());
		assertThat(linhaDe(c).get("responder_em")).isEqualTo(agora());
		assertThat(rodarAgendador()).isEqualTo(1);
		var ps = pedidos();
		assertThat(ps.get(1).get("pedido_id")).isNotEqualTo(velho.get("pedido_id"));
		assertThat(num(ps.get(1).get("ultima_msg_cliente_id"))).isEqualTo(ultima);
		assertThat(ps.get(1).get("acao")).isEqualTo("responder");
		assertThat(empresa.pedidos().getFirst().get("pedido_id")).isEqualTo(ps.get(1).get("pedido_id"));
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_12_recuperacao_mantem_responder_em_ja_agendado
	@Test
	void ca12_35_a_recuperacao_mantem_o_responder_em_ja_agendado() {
		ligarSombra();
		cliente("oi");
		long c = convA();
		var agendado = linhaDe(c).get("responder_em");
		semearPedidoAberto(c, num(mensagensDaConversa().getLast().get("id")), "pedido-interrompido", "sombra");
		agendador.recuperarInterrompidos();
		assertThat(linhaDe(c).get("responder_em")).isEqualTo(agendado);
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_13_dentro_do_horario_vai_no_request
	@Test
	void ca12_22_o_contexto_leva_dentro_do_horario_pelo_clock_e_o_fuso_da_config() {
		ligarSombra("horario_json", "{\"sex\":[[\"13:30\",\"18:00\"]]}");
		cliente("oi");
		vencer();
		rodarAgendador();
		config(numA, "horario_json", "{\"sex\":[[\"13:30\",\"18:00\"]],\"feriados\":[\"2026-10-16\"]}", "fuso", "America/Manaus");
		cliente("de novo");
		vencer();
		rodarAgendador();
		var corpos = empresa.pedidos();
		assertThat(corpos.get(0).get("contexto")).isEqualTo(Map.of("dentro_do_horario", true, "fuso", "America/Sao_Paulo"));
		assertThat(corpos.get(1).get("contexto")).isEqualTo(Map.of("dentro_do_horario", false, "fuso", "America/Manaus"));
	}

	// port: test_spec05_endpoint_sombra.py::test_agrupamento_configurado_vale
	@Test
	void ca12_27_o_agrupamento_configurado_vale() {
		ligarSombra("agrupamento_s", 30);
		cliente("oi");
		relogio.avancar(Duration.ofSeconds(29));
		assertThat(rodarAgendador()).isZero();
		relogio.avancar(Duration.ofSeconds(1));
		assertThat(rodarAgendador()).isEqualTo(1);
	}

	// port: test_spec05_endpoint_sombra.py::test_tipo_e_texto_do_atendente_e_da_ia
	@Test
	void ca12_22_tipo_e_texto_do_atendente_e_da_ia() {
		assertThat(montagem.tipoETexto(Map.of("papel", "atendente", "conteudo", "[áudio] (não transcrito)")))
				.isEqualTo(new MontagemDoPedido.TipoETexto("audio", ""));
		assertThat(montagem.tipoETexto(Map.of("papel", "atendente", "conteudo", "[mídia]")))
				.isEqualTo(new MontagemDoPedido.TipoETexto("midia", ""));
		assertThat(montagem.tipoETexto(Map.of("papel", "atendente", "conteudo", "[imagem]x")))
				.isEqualTo(new MontagemDoPedido.TipoETexto("texto", "[imagem]x"));
		assertThat(montagem.tipoETexto(Map.of("papel", "assistant", "conteudo", "[imagem] oi")))
				.isEqualTo(new MontagemDoPedido.TipoETexto("texto", "[imagem] oi"));
	}

	protected void semearPedidoAberto(long conversaId, long ultimaId, String pedidoId, String modo) {
		jdbc.sql("INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, ultima_msg_cliente_id, novas_a_partir_de_id, "
				+ "iniciado_em) VALUES (?, ?, ?, ?, ?, ?)").params(pedidoId, conversaId, modo, ultimaId, ultimaId, agora()).update();
	}
}
