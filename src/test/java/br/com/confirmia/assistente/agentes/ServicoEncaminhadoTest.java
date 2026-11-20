package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

import br.com.confirmia.assistente.nucleo.ConfigDoResolvedor;
import br.com.confirmia.assistente.nucleo.ResolvedorPorTabela;
import tools.jackson.databind.JsonNode;

/**
 * CA10.15 (D11, roteamento.py:122-179): o destino SERVICO com o servidor falso no loopback (permite_rede_interna=1): corpo e
 * cabeçalhos, reply enviado sob o lock, falhas só em WARNING, recusa pela rede segura, fora do lock. test_servico.py, os 16.
 * Os nomes do servidor nunca são resolvidos pela rede (ResolvedorPorTabela).
 */
@Import(ConfigDoResolvedor.class)
@Timeout(120)
class ServicoEncaminhadoTest extends BaseDoCerebro {

	@Autowired
	private ResolvedorPorTabela dns;

	private long servicoId;
	private long conversa;

	@BeforeEach
	void semear() {
		dns.zerar();
		servicoId = servicoDoCerebro();
		conversa = conversaDeServico(CLIENTE, servicoId);
	}

	private String nome(long id) {
		return jdbc.sql("SELECT nome FROM servico WHERE id = ?").param(id).query(String.class).single();
	}

	private String falhou(String jid, String tipo) {
		return "Serviço '" + nome(servicoId) + "' falhou para " + jid + ": " + tipo;
	}

	/** Posta, espera o serviço ser chamado (se for) e tudo assentar. */
	private void postarEAssentar(Msg m, int pedidosEsperados) {
		postar(m);
		if (pedidosEsperados > 0) {
			esperarAte(() -> servico.pedidos().size() >= pedidosEsperados, 15);
		}
		aquietar();
		assentar();
	}

	private void postarEAssentar(Msg m) {
		postarEAssentar(m, 1);
	}

	private JsonNode corpoDoPedido(int i) {
		return servico.pedidos().get(i).json();
	}

	// port: test_posta_payload_normalizado_com_headers
	// port: test_servico_individual_nao_recua_nem_poe_sufixo
	// port: test_servico_individual_grava_reply_como_enviado
	// port: test_servico_individual_grava_reply_sem_recuo
	@Test
	void ca10_15_posta_o_payload_normalizado_com_os_headers_e_envia_o_reply_sob_o_lock() {
		servico.responder(200, "{\"reply\":\"recebido ✅\"}");
		var sob = new java.util.concurrent.atomic.AtomicBoolean();
		evo.antesDeResponderSendText((pedido, id) -> sob.set(locks.ocupado(idPrincipal, CLIENTE)));
		postar(msg(CLIENTE, "ABC").push("Zé").texto("pedido nº 5 — ação"));
		esperarEnvios(1);
		assentar();
		assertThat(servico.pedidos()).hasSize(1);
		var p = servico.pedidos().getFirst();
		assertThat(p.metodo()).isEqualTo("POST");
		assertThat(p.caminho()).isEqualTo("/hook");
		assertThat(p.header("authorization")).isEqualTo(ServicoDoCerebro.SEGREDO_DO_CABECALHO);
		assertThat(p.header("x-um")).isEqualTo("1");
		assertThat(p.header("content-type")).startsWith("application/json");
		var j = p.json();
		assertThat(j.propertyNames()).containsExactly("jid", "tipo_jid", "autor_jid", "autor_nome", "tipo", "texto", "mensagem_id",
				"timestamp");
		assertThat(j.get("jid").asString()).isEqualTo(CLIENTE);
		assertThat(j.get("tipo_jid").asString()).isEqualTo("individual");
		assertThat(j.get("autor_jid").asString()).isEqualTo(CLIENTE);
		assertThat(j.get("autor_nome").asString()).isEqualTo("Zé");
		assertThat(j.get("tipo").asString()).isEqualTo("texto");
		assertThat(j.get("texto").asString()).isEqualTo("pedido nº 5 — ação");
		assertThat(j.get("mensagem_id").asString()).isEqualTo("ABC");
		assertThat(j.get("timestamp").asLong()).isEqualTo(1_700_000_000L);
		assertThat(textosEnviados()).containsExactly("recebido ✅");
		assertThat(sob.get()).as("o envio do reply sai com o lock da conversa").isTrue();
		assertThat(claude.pedidos()).isEmpty();
		assertThat(papeis(conversa)).containsExactly("user", "assistant");
		assertThat(mensagens(conversa).get(0).get("conteudo")).isEqualTo(carimbo() + " pedido nº 5 — ação");
		assertThat(mensagens(conversa).get(1).get("conteudo")).isEqualTo("recebido ✅");
		assertThat(mensagens(conversa).get(0).get("autor_nome")).isEqualTo("Zé");
		assertThat(usos(conversa)).isEmpty();
	}

	// port: test_sem_reply_nao_envia
	@Test
	void ca10_15_sem_reply_nada_e_enviado_e_so_o_user_e_gravado() {
		servico.responder(200, "{\"ok\":true}");
		postarEAssentar(msg(CLIENTE).texto("oi"));
		assertThat(envios()).isEmpty();
		assertThat(papeis(conversa)).containsExactly("user");
	}

	static Stream<Arguments> respostasEstranhas() {
		return Stream.of(Arguments.of("html", 200, "text/html", "<html>nao e json</html>"), Arguments.of("vazio", 200, "application/json", ""),
				Arguments.of("lista", 200, "application/json", "[\"reply\",\"x\"]"), Arguments.of("string", 200, "application/json", "\"reply\""),
				Arguments.of("null", 200, "application/json", "null"), Arguments.of("numero", 200, "application/json", "{\"reply\":123}"),
				Arguments.of("reply null", 200, "application/json", "{\"reply\":null}"),
				Arguments.of("reply lista", 200, "application/json", "{\"reply\":[\"a\"]}"),
				Arguments.of("reply objeto", 200, "application/json", "{\"reply\":{\"texto\":\"a\"}}"),
				Arguments.of("reply espacos", 200, "application/json", "{\"reply\":\"   \"}"),
				Arguments.of("reply so quebra", 200, "application/json", "{\"reply\":\"\\n\\t\"}"),
				Arguments.of("reply bool", 200, "application/json", "{\"reply\":true}"),
				Arguments.of("json truncado", 200, "application/json", "{\"reply\":\"oi"),
				Arguments.of("json com lixo no fim", 200, "application/json", "{\"reply\":\"oi\"} lixo"),
				Arguments.of("204", 204, "application/json", ""), Arguments.of("500 com reply", 500, "application/json", "{\"reply\":\"erro interno\"}"),
				Arguments.of("404", 404, "text/plain", "not found"), Arguments.of("401", 401, "application/json", "{\"reply\":\"x\"}"));
	}

	// port: test_respostas_estranhas_nao_quebram
	@ParameterizedTest(name = "{0}")
	@MethodSource("respostasEstranhas")
	void ca10_15_resposta_estranha_do_servico_nao_envia_nada_e_nao_quebra(String nome, int status, String tipo, String corpo) {
		if (corpo.isEmpty()) {
			servico.responderVazio(status);
		}
		else {
			servico.responderTexto(status, tipo, corpo);
		}
		postarEAssentar(msg(CLIENTE).texto("oi"));
		assertThat(envios()).isEmpty();
		assertThat(papeis(conversa)).containsExactly("user");
		if (status >= 300) {
			assertThat(log.tem("WARNING", falhou(CLIENTE, "HTTPStatusError"))).as(log.tudo()).isTrue();
		}
		assertThat(locks.quantos()).isZero();
	}

	@Test
	void ca10_15_302_nao_e_seguido_e_da_o_warning() {
		servico.redirecionar();
		postarEAssentar(msg(CLIENTE).texto("oi"));
		assertThat(servico.pedidos()).hasSize(1);
		assertThat(envios()).isEmpty();
		assertThat(log.tem("WARNING", falhou(CLIENTE, "HTTPStatusError"))).isTrue();
	}

	@Test
	void ca10_15_corpo_json_com_nan_e_valido_como_no_json_loads_do_python() {
		servico.responder(200, "{\"reply\":\"com nan\",\"x\":NaN}");
		postar(msg(CLIENTE).texto("oi"));
		esperarEnvios(1);
		assentar();
		assertThat(textosEnviados()).containsExactly("com nan");
	}

	@Test
	void ca10_15_reply_e_enviado_sem_strip_e_com_unicode_e_tamanho_grande() {
		String reply = "  olá 🌍\n" + "x".repeat(50_000) + "  ";
		servico.responder(200, ServidorLoopback.JSON.writeValueAsString(java.util.Map.of("reply", reply)));
		postar(msg(CLIENTE).texto("oi"));
		esperarEnvios(1);
		assentar();
		assertThat(textosEnviados()).containsExactly(reply);
		assertThat(mensagens(conversa).get(1).get("conteudo")).isEqualTo(reply);
	}

	// port: test_servico_fora_do_ar (ConnectError)
	@Test
	void ca10_15_conexao_recusada_da_o_warning_com_connecterror_e_nada_e_enviado() {
		long fechado = servicoEm(ServidorLoopback.urlFechada() + "/hook", "{}", 1);
		long c = conversaDeServico(TERCEIRO, fechado);
		postar(msg(TERCEIRO).texto("oi"));
		esperarAte(() -> log.tem("WARNING", "Serviço '" + nome(fechado) + "' falhou para " + TERCEIRO + ": ConnectError"), 15);
		aquietar();
		assertThat(envios()).isEmpty();
		assertThat(papeis(c)).containsExactly("user");
	}

	// port: test_servico_fora_do_ar (RemoteProtocolError)
	@Test
	void ca10_15_servidor_que_derruba_a_conexao_da_o_warning_e_nada_e_enviado() {
		servico.derrubar();
		postarEAssentar(msg(CLIENTE).texto("oi"));
		assertThat(envios()).isEmpty();
		assertThat(log.linhas().stream().anyMatch(l -> l.startsWith("WARNING Serviço '" + nome(servicoId) + "' falhou para " + CLIENTE + ": ")))
			.isTrue();
		assertThat(log.tem("WARNING", falhou(CLIENTE, "RemoteProtocolError"))).isTrue();
	}

	// port: test_servico_lento_estoura_timeout_total
	// port: test_timeout_configurado_em_10s
	@Test
	@Timeout(60)
	void ca10_15_servidor_que_trava_estoura_o_prazo_total_de_10_s_e_nada_e_enviado() {
		servico.silencio();
		long inicio = System.nanoTime();
		postar(msg(CLIENTE).texto("oi"));
		esperarAte(() -> log.linhas().stream().anyMatch(l -> l.startsWith("WARNING Serviço '" + nome(servicoId) + "' falhou para " + CLIENTE + ": ")), 25);
		double segundos = (System.nanoTime() - inicio) / 1e9;
		assertThat(segundos).isBetween(9.0, 20.0);
		assertThat(log.linhas().stream().anyMatch(l -> l.contains(": ReadTimeout") || l.contains(": TimeoutError"))).isTrue();
		aquietar();
		assertThat(envios()).isEmpty();
		assertThat(locks.quantos()).isZero();
	}

	// port: test_reply_mas_envio_falha_nao_grava_assistant
	@Test
	void ca10_15_reply_com_envio_que_falha_nao_grava_o_assistant() {
		servico.responder(200, "{\"reply\":\"oi\"}");
		evo.falhar("sendtext", "500");
		postar(msg(CLIENTE).texto("oi"));
		esperarAte(() -> evo.chamadas("sendtext").size() >= 1, 15);
		assentar();
		assertThat(papeis(conversa)).containsExactly("user");
	}

	// port: test_headers_com_unicode_nao_quebram
	@Test
	void ca10_15_headers_com_unicode_nao_quebram_nada() {
		long s = servicoEm(servico.hook(), "{\"X-Nome\":\"João ção 🚀\"}", 1);
		long c = conversaDeServico(TERCEIRO, s);
		postar(msg(TERCEIRO).texto("oi"));
		aquietar();
		assentar();
		assertThat(papeis(c)).startsWith("user");
		assertThat(locks.quantos()).isZero();
	}

	// port: test_headers_json_corrompido_no_banco
	@ParameterizedTest
	@ValueSource(strings = { "nao json", "{\"a\":", "[1,2]", "42", "\"texto\"" })
	void ca10_15_headers_json_corrompido_da_falha_sem_pedido_e_sem_quebrar(String headers) {
		jdbc.sql("UPDATE servico SET headers_json = ? WHERE id = ?").params(headers, servicoId).update();
		servico.responder(200, "{\"reply\":\"nao deve sair\"}");
		postarEAssentar(msg(CLIENTE).texto("oi"), 0);
		assertThat(servico.pedidos()).isEmpty();
		assertThat(envios()).isEmpty();
		assertThat(log.linhas().stream().anyMatch(l -> l.startsWith("WARNING Serviço '" + nome(servicoId) + "' falhou para " + CLIENTE + ": ")))
			.isTrue();
		assertThat(papeis(conversa)).containsExactly("user");
	}

	@Test
	void ca10_15_headers_json_null_ou_vazio_posta_sem_cabecalho_extra() {
		jdbc.sql("UPDATE servico SET headers_json = 'null' WHERE id = ?").param(servicoId).update();
		postarEAssentar(msg(CLIENTE).texto("oi"));
		assertThat(servico.pedidos()).hasSize(1);
		assertThat(servico.pedidos().getFirst().header("authorization")).isNull();
	}

	// port: test_servico_inativo_ou_inexistente
	@Test
	void ca10_15_servico_inativo_ou_inexistente_da_o_warning_do_roteamento_e_nenhum_pedido() {
		long inativo = servicoEm(servico.hook(), "{}", 1);
		jdbc.sql("UPDATE servico SET ativo = 0 WHERE id = ?").param(inativo).update();
		long c1 = conversaDeServico(TERCEIRO, inativo);
		jdbc.sql("INSERT INTO conversa (numero_id, jid, tipo_jid, destino_tipo, destino_id, autorizada, criada_em) "
				+ "VALUES (?, ?, 'individual', 'SERVICO', 4242, 1, '2026-10-01T00:00:00')").params(idPrincipal, HUMANO).update();
		postar(msg(TERCEIRO).texto("oi"));
		postar(msg(HUMANO).texto("oi"));
		aquietar();
		assertThat(servico.pedidos()).isEmpty();
		assertThat(log.tem("WARNING", "Conversa " + TERCEIRO + " aponta para o serviço " + inativo + ", inexistente ou inativo")).isTrue();
		assertThat(log.tem("WARNING", "Conversa " + HUMANO + " aponta para o serviço 4242, inexistente ou inativo")).isTrue();
		assertThat(papeis(c1)).isEmpty();
	}

	// port: test_comando_nao_e_interpretado_no_servico
	@Test
	void ca10_15_comando_nao_e_interpretado_vai_como_texto_ao_servico() {
		postarEAssentar(msg(CLIENTE).texto("LIMPAR"));
		assertThat(servico.pedidos()).hasSize(1);
		assertThat(corpoDoPedido(0).get("texto").asString()).isEqualTo("LIMPAR");
		assertThat(envios()).isEmpty();
		postarEAssentar(msg(CLIENTE).texto("ANOTAR um fato"), 2);
		assertThat(fatos(conversa)).isEmpty();
		assertThat(corpoDoPedido(1).get("texto").asString()).isEqualTo("ANOTAR um fato");
	}

	// port: test_servico_em_grupo_filtra_mencao
	// port: test_servico_recebe_texto_recuado_e_historico_com_cabecalho
	// port: test_servico_grupo_grava_reply_recuado
	@Test
	void ca10_15_em_grupo_a_mencao_e_filtrada_e_o_texto_vai_recuado() {
		long g = conversa(idPrincipal, GRUPO, "grupo", 1, "SERVICO", servicoId, 0, null);
		servico.responder(200, "{\"reply\":\"linha um\\nlinha dois\"}");
		postar(msg(GRUPO).participant(MEMBRO).texto("sem mencao"));
		aquietar();
		assertThat(servico.pedidos()).isEmpty();
		postar(msg(GRUPO).participant(MEMBRO).mencionando("@" + TEL1 + " pedido\nsegunda linha", JID1));
		esperarEnvios(1);
		assentar();
		var j = corpoDoPedido(0);
		assertThat(j.get("texto").asString()).isEqualTo("pedido\n  segunda linha");
		assertThat(j.get("tipo_jid").asString()).isEqualTo("grupo");
		assertThat(j.get("autor_jid").asString()).isEqualTo(MEMBRO);
		assertThat(mensagens(g).get(0).get("conteudo")).isEqualTo(carimbo() + " (…0013) Fulano: pedido\n  segunda linha");
		assertThat(mensagens(g).get(1).get("conteudo")).isEqualTo("  linha um\n  linha dois");
		assertThat(textosEnviados()).containsExactly("linha um\nlinha dois");
	}

	// port: test_servico_recebe_audio_transcrito
	@Test
	void ca10_15_audio_transcrito_e_encaminhado_como_tipo_audio() {
		transcritor.devolver("áudio virou texto");
		evo.midia("bytes-do-audio".getBytes());
		postarEAssentar(msg(CLIENTE).audio(3));
		var j = corpoDoPedido(0);
		assertThat(j.get("tipo").asString()).isEqualTo("audio");
		assertThat(j.get("texto").asString()).isEqualTo("áudio virou texto");
		assertThat(transcritor.pedidos()).hasSize(1);
		assertThat(mensagens(conversa).get(0).get("conteudo")).isEqualTo(carimbo() + " [áudio] áudio virou texto");
	}

	// port: test_servico_recebe_imagem_sem_baixar
	@Test
	void ca10_15_imagem_e_encaminhada_sem_baixar() {
		postarEAssentar(msg(CLIENTE).imagem("x", "image/png"));
		var j = corpoDoPedido(0);
		assertThat(j.get("tipo").asString()).isEqualTo("imagem");
		assertThat(j.get("texto").asString()).isEqualTo("x");
		assertThat(evo.chamadas("midia")).isEmpty();
		assertThat(mensagens(conversa).get(0).get("conteudo")).isEqualTo(carimbo() + " [imagem] x");
	}

	@Test
	void ca10_15_url_da_rede_interna_sem_permissao_da_o_warning_recusado_sem_pedido_nenhum() {
		long s = servicoEm(servico.hook(), "{\"Authorization\":\"" + ServicoDoCerebro.SEGREDO_DO_CABECALHO + "\"}", 0);
		long c = conversaDeServico(TERCEIRO, s);
		postar(msg(TERCEIRO).texto("oi"));
		esperarAte(() -> log.tem("WARNING", "Serviço '" + nome(s) + "' recusado para " + TERCEIRO + ": rede_interna"), 15);
		aquietar();
		assertThat(servico.pedidos()).isEmpty();
		assertThat(envios()).isEmpty();
		assertThat(papeis(c)).containsExactly("user");
	}

	@ParameterizedTest
	@ValueSource(strings = { "http://servico.exemplo.test/hook:host_nao_resolve", "ftp://servico.exemplo.test/hook:host_nao_resolve",
			"nao e uma url:url_invalida", "http://127.0.0.1:1/hook:rede_interna", "http://[::1]:1/hook:rede_interna",
			"http://169.254.169.254/latest:rede_interna", "http://localhost:1/hook:rede_interna", "http://0x7f.1:1/hook:rede_interna" })
	void ca10_15_a_rede_segura_recusa_com_o_codigo_do_motivo_e_nenhum_pedido_sai(String urlEMotivo) {
		int i = urlEMotivo.lastIndexOf(':');
		String url = urlEMotivo.substring(0, i);
		String motivo = urlEMotivo.substring(i + 1);
		dns.naoResolve("servico.exemplo.test");
		// No Python o dns_falso do conftest resolve localhost para 127.0.0.1 (o getaddrinfo real faria o mesmo); o ftp:// não é
		// checado por esquema em conferir_url (rede_segura.py:46-71): o host que não resolve já é host_nao_resolve
		dns.mapear("localhost", "127.0.0.1");
		long s = servicoEm(url, "{}", 0);
		long c = conversaDeServico(TERCEIRO, s);
		postar(msg(TERCEIRO).texto("oi"));
		esperarAte(() -> log.tem("WARNING", "Serviço '" + nome(s) + "' recusado para " + TERCEIRO + ": " + motivo), 15);
		aquietar();
		assertThat(servico.pedidos()).isEmpty();
		assertThat(papeis(c)).containsExactly("user");
		assertThat(log.tudo()).doesNotContain("servico.exemplo.test");
	}

	// port: test_postar_no_servico_com_conversa_apagada_nao_levanta
	@Test
	void ca10_15_conversa_apagada_entre_o_post_e_o_envio_nao_levanta_e_solta_tudo() {
		servico.responder(200, "{\"reply\":\"oi\"}");
		servico.segurar();
		postar(msg(CLIENTE).texto("oi"));
		assertThat(servico.aguardarEntrada(1)).isTrue();
		jdbc.sql("DELETE FROM conversa WHERE id = ?").param(conversa).update();
		servico.liberar();
		aquietar();
		assentar();
		assertThat(contar("mensagem", "")).isZero();
		assertThat(locks.quantos()).isZero();
		assertThat(log.tem("ERROR", "Falha ao repassar a resposta do serviço '" + nome(servicoId) + "'")).isTrue();
	}

	@Test
	void ca10_15_o_lock_da_conversa_nao_fica_preso_durante_o_post() {
		servico.segurar();
		servico.responder(200, "{\"reply\":\"ok\"}");
		postar(msg(CLIENTE).texto("primeira"));
		assertThat(servico.aguardarEntrada(1)).isTrue();
		esperarAte(() -> locks.quantos() == 0, 10);
		// a próxima mensagem da conversa é tratada enquanto o serviço segura a primeira
		postar(msg(CLIENTE).texto("segunda"));
		assertThat(servico.aguardarEntrada(2)).as("a segunda mensagem foi tratada com a primeira presa no serviço").isTrue();
		servico.liberar();
		esperarEnvios(2);
		assentar();
		assertThat(servico.pedidos()).hasSize(2);
	}

	@Test
	void ca10_15_envio_do_reply_sai_pelo_lock_e_a_gravacao_antes_de_soltar() {
		servico.responder(200, "{\"reply\":\"oi\"}");
		postar(msg(CLIENTE).texto("a"));
		esperarEnvios(1);
		assentar();
		assertThat(enviadasRegistradas(idPrincipal)).hasSize(1);
		assertThat(papeis(conversa)).containsExactly("user", "assistant");
	}

	@Test
	void ca10_15_nenhum_uso_e_gravado_e_o_limite_diario_nao_se_aplica() {
		jdbc.sql("UPDATE conversa SET limite_diario_usd = 0 WHERE id = ?").param(conversa).update();
		servico.responder(200, "{\"reply\":\"ok\"}");
		postar(msg(CLIENTE).texto("oi"));
		esperarEnvios(1);
		assentar();
		assertThat(textosEnviados()).containsExactly("ok");
		assertThat(contar("uso", "")).isZero();
	}

	@Test
	void ca10_15_mensagem_dez_servicos_em_paralelo_nao_se_misturam() {
		var jids = new java.util.ArrayList<String>();
		for (int i = 50; i < 60; i++) {
			conversaDeServico(jidN(i), servicoId);
			jids.add(jidN(i));
		}
		servico.responder(200, "{\"reply\":\"ok\"}");
		for (String jid : jids) {
			postar(msg(jid).texto("de " + jid));
		}
		esperarEnvios(10);
		assentar();
		var recebidos = servico.pedidos().stream().map(p -> p.json().get("jid").asString()).sorted().toList();
		assertThat(recebidos).isEqualTo(jids.stream().sorted().toList());
		for (var p : servico.pedidos()) {
			assertThat(p.json().get("texto").asString()).isEqualTo("de " + p.json().get("jid").asString());
		}
	}
}
