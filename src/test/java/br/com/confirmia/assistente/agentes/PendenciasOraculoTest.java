package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import br.com.confirmia.assistente.central.CentralFalsa.Resp;
import tools.jackson.databind.JsonNode;

/**
 * O oraculo do Python (CA11b.3, CA11b.4, CA11b.6, D2, D3, D8): os casos de {@code central/pendencias-python-11b.json}, gerados por
 * {@code python/gerar_fixtures_pendencias.py} com o central.py de C:\Git\pessoal\assistente-py (instante fixo 2026-10-22T10:00-03:00). Cada
 * caso traz a entrada tipada (int, float, str, bool, null, json) e o que o Python devolveu: a mensagem do erro, ou o corpo, o
 * caminho e a query que iriam a Central; e, das rotinas, a chave da reserva e o texto do lembrete. Em divergencia o Python manda.
 *
 * <p>
 * Aqui a chave e o texto saem pela rotina de verdade: um item na Central falsa, uma volta, e o que ficou na reserva e no sendText.
 */
@Timeout(600)
class PendenciasOraculoTest extends BaseDaRotina {

	private static final JsonNode RAIZ;

	static {
		try (var in = PendenciasOraculoTest.class.getResourceAsStream("/central/pendencias-python-11b.json")) {
			RAIZ = ServidorLoopback.JSON.readTree(new String(in.readAllBytes(), StandardCharsets.UTF_8));
		}
		catch (IOException erro) {
			throw new IllegalStateException(erro);
		}
	}

	static Stream<Arguments> casos(String secao) {
		var l = new ArrayList<Arguments>();
		int i = 0;
		for (JsonNode c : RAIZ.get(secao)) {
			String r = (c.has("entrada") ? c.get("entrada").toString() : c.get("item").toString()).replaceAll("\\p{Cntrl}", "?");
			l.add(Arguments.of(String.format("%03d %s", i++, r.length() > 80 ? r.substring(0, 80) : r), c));
		}
		return l.stream();
	}

	static Stream<Arguments> titulo() {
		return casos("titulo");
	}

	static Stream<Arguments> observacao() {
		return casos("observacao");
	}

	static Stream<Arguments> prazo() {
		return casos("prazo");
	}

	static Stream<Arguments> prioridade() {
		return casos("prioridade");
	}

	static Stream<Arguments> lembrarEm() {
		return casos("lembrar_em");
	}

	static Stream<Arguments> status() {
		return casos("status");
	}

	static Stream<Arguments> ate() {
		return casos("ate");
	}

	static Stream<Arguments> id() {
		return casos("id");
	}

	static Stream<Arguments> revisao() {
		return casos("revisao");
	}

	static Stream<Arguments> chaveLembrete() {
		return casos("chave_lembrete");
	}

	static Stream<Arguments> textoLembrete() {
		return casos("texto_lembrete");
	}

	static Stream<Arguments> chaveRevisao() {
		return casos("chave_revisao");
	}

	/** Compara o que o executor fez com o que o Python fez: o erro, ou o corpo (na ordem das chaves), o caminho e a query. */
	private void conferir(String nome, Map<String, Object> args, JsonNode caso) throws Exception {
		relogio.definir(LocalDateTime.of(2026, 10, 22, 10, 0));
		central.roteiro(Resp.json(200, Map.of("texto", "T", "descricao", "d", "chave", "k")));
		boolean erro = !caso.get("erro").isNull();
		if (erro) {
			Exception e = falha(nome, args);
			assertThat(e.getMessage()).isEqualTo(caso.get("erro").asString());
			assertThat(ehErroCentral(e)).isTrue();
			semPedidos();
			return;
		}
		exec(nome, args);
		assertThat(central.pedidos()).hasSize(1);
		var p = primeiroPedido();
		assertThat(p.relativo()).isEqualTo(caso.get("caminho").asString());
		JsonNode corpo = caso.get("corpo");
		if (corpo != null && !corpo.isNull()) {
			JsonNode real = p.json();
			assertThat(fieldNames(real)).as("ordem das chaves").isEqualTo(fieldNames(corpo));
			assertThat(real).isEqualTo(corpo);
		}
		else {
			assertThat(p.corpo()).isEmpty();
		}
		JsonNode params = caso.get("params");
		var esperado = new LinkedHashMap<String, String>();
		if (params != null && !params.isNull()) {
			params.properties().forEach(e -> esperado.put(e.getKey(), e.getValue().asString()));
		}
		assertThat(p.params()).isEqualTo(esperado);
	}

	private static List<String> fieldNames(JsonNode n) {
		var l = new ArrayList<String>();
		n.propertyNames().forEach(l::add);
		return l;
	}

	private static Map<String, Object> um(String campo, JsonNode entrada) {
		var m = new LinkedHashMap<String, Object>();
		m.put(campo, CasosDoPython.valor(entrada));
		return m;
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("titulo")
	void ca11b_3_oraculo_titulo(String rotulo, JsonNode caso) throws Exception {
		var a = um("titulo", caso.get("entrada"));
		conferir("central_pendencia_criar", a, caso);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("observacao")
	void ca11b_3_oraculo_observacao(String rotulo, JsonNode caso) throws Exception {
		var a = um("observacao", caso.get("entrada"));
		a.put("titulo", "X");
		conferir("central_pendencia_criar", a, caso);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("prazo")
	void ca11b_3_oraculo_prazo(String rotulo, JsonNode caso) throws Exception {
		var a = um("prazo", caso.get("entrada"));
		a.put("titulo", "X");
		conferir("central_pendencia_criar", a, caso);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("prioridade")
	void ca11b_3_oraculo_prioridade(String rotulo, JsonNode caso) throws Exception {
		var a = um("prioridade", caso.get("entrada"));
		a.put("titulo", "X");
		conferir("central_pendencia_criar", a, caso);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("lembrarEm")
	void ca11b_4_oraculo_lembrar_em(String rotulo, JsonNode caso) throws Exception {
		var a = um("lembrar_em", caso.get("entrada"));
		a.put("titulo", "X");
		conferir("central_pendencia_criar", a, caso);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("status")
	void ca11b_3_oraculo_status(String rotulo, JsonNode caso) throws Exception {
		conferir("central_pendencias", um("status", caso.get("entrada")), caso);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("ate")
	void ca11b_3_oraculo_ate(String rotulo, JsonNode caso) throws Exception {
		conferir("central_pendencias", um("ate", caso.get("entrada")), caso);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("id")
	void ca11b_3_oraculo_id(String rotulo, JsonNode caso) throws Exception {
		conferir(caso.get("ferramenta").asString(), um("id", caso.get("entrada")), caso);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("revisao")
	void ca11b_6_oraculo_competencia_e_mes_padrao(String rotulo, JsonNode caso) throws Exception {
		var hoje = LocalDate.parse(caso.get("hoje").asString());
		conferir("central_revisao", caso.get("entrada").get("t").asString().equals("null") ? new LinkedHashMap<>() : um("competencia", caso.get("entrada")),
				caso, hoje);
	}

	private void conferir(String nome, Map<String, Object> args, JsonNode caso, LocalDate hoje) throws Exception {
		// o Python da "hoje" fixo; o Clock de teste vai para o meio-dia desse dia (SP)
		relogio.definir(LocalDateTime.of(hoje, java.time.LocalTime.NOON));
		central.roteiro(Resp.json(200, Map.of("texto", "T")));
		if (!caso.get("erro").isNull()) {
			Exception e = falha(nome, args);
			assertThat(e.getMessage()).isEqualTo(caso.get("erro").asString());
			semPedidos();
			return;
		}
		exec(nome, args);
		assertThat(central.pedidos()).hasSize(1);
		assertThat(primeiroPedido().relativo()).isEqualTo(caso.get("caminho").asString());
		assertThat(primeiroPedido().params()).isEmpty();
	}

	// ---------------------------------------------------------------------------------------- chaves das rotinas

	private static Object item(JsonNode n) {
		return ServidorLoopback.JSON.convertValue(n, Object.class);
	}

	private static boolean temSurrogateSolto(String s) {
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (Character.isHighSurrogate(c) && i + 1 < s.length() && Character.isLowSurrogate(s.charAt(i + 1))) {
				i++;
			}
			else if (Character.isSurrogate(c)) {
				return true;
			}
		}
		return false;
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("chaveLembrete")
	void ca11b_8_oraculo_chave_do_lembrete(String rotulo, JsonNode caso) {
		JsonNode it = caso.get("item");
		falsa.lembretes.add(item(it));
		String erro = caso.get("erro").isNull() ? null : caso.get("erro").asString();
		JsonNode chave = caso.get("chave");
		boolean idGigante = it.has("id") && it.get("id").isIntegralNumber() && it.get("id").bigIntegerValue().compareTo(BigInteger.valueOf(Long.MAX_VALUE)) > 0;
		if (erro != null) {
			// a data que estoura o datetime derruba a volta (fora do try por item, D8)
			org.assertj.core.api.Assertions.assertThatThrownBy(this::volta).isInstanceOf(RuntimeException.class);
			assertThat(reservas()).isZero();
			assertThat(tentativas()).isZero();
		}
		else if (chave.isNull()) {
			assertThat(volta()).isZero();
			assertThat(reservas()).isZero();
			assertThat(tentativas()).isZero();
		}
		else if (temSurrogateSolto(chave.get(1).asString())) {
			// o sqlite3 do Python nao grava texto com surrogate solto: UnicodeEncodeError, item falha sem reserva nem envio.
			// O surrogate precisa chegar pelo fio como escape \ud800 (o json.loads do Python o devolve solto), entao o corpo e cru.
			var esc = new StringBuilder();
			for (char c : chave.get(1).asString().toCharArray()) {
				esc.append(c < 0x80 ? String.valueOf(c) : String.format("\\u%04x", (int) c));
			}
			falsa.corpoLembretes = ("{\"itens\":[{\"id\":" + chave.get(0).asLong() + ",\"lembrarEm\":\"" + esc + "\"}],\"texto\":\"Lembretes\"}")
					.getBytes(java.nio.charset.StandardCharsets.UTF_8);
			assertThat(volta()).isZero();
			assertThat(reservas()).isZero();
			assertThat(tentativas()).isZero();
			assertThat(log.linhas().stream().anyMatch(l -> l.startsWith("WARNING Lembrete da pendência " + chave.get(0).bigIntegerValue()
					+ ": falha (UnicodeEncodeError)"))).as(String.join("\n", log.linhas())).isTrue();
		}
		else if (idGigante) {
			// o Python falha o item no sqlite3 com OverflowError; o Java confere o limite e falha o item com o mesmo nome
			assertThat(volta()).isZero();
			assertThat(reservas()).isZero();
			assertThat(tentativas()).isZero();
			assertThat(log.linhas().stream().anyMatch(l -> l.startsWith("WARNING Lembrete da pendência " + chave.get(0).bigIntegerValue()
					+ ": falha (OverflowError)"))).as(String.join("\n", log.linhas())).isTrue();
		}
		else {
			assertThat(volta()).isEqualTo(1);
			var linhas = jdbc.sql("SELECT pendencia_id, lembrar_em FROM central_lembrete").query().listOfRows();
			assertThat(linhas).hasSize(1);
			assertThat(num(linhas.getFirst().get("pendencia_id"))).isEqualTo(chave.get(0).longValue());
			assertThat(linhas.getFirst().get("lembrar_em")).isEqualTo(chave.get(1).asString());
			assertThat(tentativas()).isEqualTo(1);
		}
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("textoLembrete")
	void ca11b_7_oraculo_texto_do_lembrete(String rotulo, JsonNode caso) {
		var m = new LinkedHashMap<String, Object>();
		m.put("id", 7);
		m.put("lembrarEm", LEMB);
		m.putAll((Map<String, Object>) item(caso.get("item")));
		falsa.lembretes.add(m);
		assertThat(volta()).isEqualTo(1);
		assertThat(textos()).containsExactly(caso.get("texto").asString());
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("chaveRevisao")
	void ca11b_11_oraculo_chave_e_texto_da_revisao(String rotulo, JsonNode caso) {
		falsa.pendentes.add(item(caso.get("item")));
		JsonNode chave = caso.get("chave");
		assertThat(voltaRev()).isEqualTo(!chave.isNull() && !chave.get(2).asString().isEmpty() ? 1 : 0);
		if (chave.isNull() || chave.get(2).asString().isEmpty()) {
			assertThat(reservasRev()).isZero();
			assertThat(tentativas()).isZero();
			assertThat(marcacoesDeRevisao()).isZero();
			return;
		}
		var linhas = jdbc.sql("SELECT competencia, gerada_em FROM central_revisao").query().listOfRows();
		assertThat(linhas).hasSize(1);
		assertThat(linhas.getFirst().get("competencia")).isEqualTo(chave.get(0).asString());
		assertThat(linhas.getFirst().get("gerada_em")).isEqualTo(chave.get(1).asString());
		assertThat(textos()).containsExactly(chave.get(2).asString());
		assertThat(central.pedidos("POST", "/enviada").getFirst().caminho()).isEqualTo(PREFIXO + "/revisoes/" + chave.get(0).asString() + "/enviada");
	}
}
