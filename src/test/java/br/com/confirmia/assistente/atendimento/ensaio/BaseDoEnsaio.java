package br.com.confirmia.assistente.atendimento.ensaio;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;
import br.com.confirmia.assistente.atendimento.BaseDaNuvem;
import br.com.confirmia.assistente.atendimento.envios.BaseDoEnvioEmMassa;
import br.com.confirmia.assistente.atendimento.envios.SorteioDeTeste;
import br.com.confirmia.assistente.atendimento.retomada.LacoDaRetomada;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

import tools.jackson.databind.JsonNode;

/**
 * Base do ensaio ponta a ponta da primeira clinica (lancamento de 30/11): ATENDIMENTO com a IA na nuvem (Anthropic falsa no loopback), a Evolution falsa do
 * loopback, o relogio injetado e TODAS as chaves do caminho ligadas so aqui (modelo de nicho, proximo passo, retomada e painel do cliente). Nada de rede, de
 * WhatsApp ou de e-mail de verdade: dado sintetico (dominio example.com, telefones 55000000000NN e 55429999900NN).
 *
 * <p>
 * A clinica e criada pela API da equipe (C1) no cliente 2; o cliente 1 (a instalacao) existe como em toda classe de atendimento e serve de "outro cliente".
 * Cada passo do roteiro e um metodo {@code passoN} que devolve o que o seguinte precisa, para cada teste montar so o que o passo dele exige.
 */
@TestPropertySource(properties = {"assistente.modelo-de-nicho.ativo=true", "assistente.proximo-passo.ativo=true", "assistente.retomada.ativo=true",
		"assistente.painel-cliente.ativo=true", "assistente.painel-cliente.suporte-whatsapp=5500000000000"})
@Import(BaseDoEnvioEmMassa.Duplos.class)
abstract class BaseDoEnsaio extends BaseDaNuvem {

	static final String EMAIL_DA_CLINICA = "ana.silva@example.com";
	static final String PACIENTE_1 = "5542999990011@s.whatsapp.net";
	static final String PACIENTE_2 = "5542999990012@s.whatsapp.net";
	static final String PACIENTE_3 = "5542999990013@s.whatsapp.net";
	static final String GRUPO_DA_CLINICA = "120363000000000077@g.us";
	static final String SENHA_NOVA = "senha-nova-da-clinica-123";

	@Autowired
	protected LacoDaRetomada laco;
	@Autowired
	protected SorteioDeTeste sorteio;

	/** O que o roteiro vai deixando pronto: a clinica, o usuario dela com a sessao, o numero e a instancia. */
	protected static final class Clinica {
		long clienteId;
		long usuarioId;
		String login;
		String senhaTemporaria;
		String token;
		long numeroId;
		String instancia;
		String tokenDeAcesso;
	}

	/** O agendador numa thread sem cliente, como o laco de producao: ele percorre os clientes ativos (o teste traz o cliente 1 ligado, e o 2 nao entra nele). */
	@Override
	protected int rodarAgendador() {
		var criadas = ForaDoContexto.chamar(() -> agendador.ciclo());
		esperar(criadas);
		return criadas.size();
	}

	/** Uma volta da retomada em cada cliente ativo, numa thread sem cliente. Devolve quantas tentativas sairam. */
	protected int voltaDaRetomada() {
		return ForaDoContexto.chamar(laco::voltarEmCadaCliente);
	}

	// --- HTTP fora do contexto do teste (como o pedido de producao) ---

	protected MvcResult http(String metodo, String url, String token, String corpo) {
		var pedido = MockMvcRequestBuilders.request(HttpMethod.valueOf(metodo), url);
		if (token != null) {
			pedido.header("Authorization", "Bearer " + token);
		}
		if (corpo != null) {
			pedido.contentType(MediaType.APPLICATION_JSON).content(corpo.getBytes(StandardCharsets.UTF_8));
		}
		return ForaDoContexto.chamar(() -> chamar(pedido));
	}

	protected MvcResult http(String metodo, String url, String token, Map<String, ?> corpo) {
		return http(metodo, url, token, JSON.writeValueAsString(corpo));
	}

	protected MvcResult httpGet(String url, String token) {
		return http("GET", url, token, (String) null);
	}

	protected static Map<String, Object> mapa(Object... pares) {
		var m = new LinkedHashMap<String, Object>();
		for (int i = 0; i < pares.length; i += 2) {
			m.put((String) pares[i], pares[i + 1]);
		}
		return m;
	}

	protected String tokenDaEquipe() {
		long agora = relogio.instant().getEpochSecond();
		return assinar(CABECALHO, "{\"sub\":\"e:1\",\"v\":1,\"iat\":" + agora + ",\"exp\":" + (agora + 3600) + "}", SEGREDO);
	}

	// --- banco de um cliente (dono do schema, RLS forcado) ---

	protected <T> T noCliente(long cliente, Function<JdbcClient, T> consulta) {
		return consulta.apply(JdbcClient.create(PostgresDeTeste.compartilhado().comoDonoDoCliente(cliente)));
	}

	protected <T> T escalar(long cliente, Class<T> tipo, String sql, Object... parametros) {
		return noCliente(cliente, j -> j.sql(sql).params(parametros).query(tipo).single());
	}

	protected List<Map<String, Object>> linhas(long cliente, String sql, Object... parametros) {
		return noCliente(cliente, j -> j.sql(sql).params(parametros).query().listOfRows());
	}

	protected static long numero(Object valor) {
		return ((Number) valor).longValue();
	}

	// --- o roteiro ---

	/** Passo 1: a equipe (o dono) cria a clinica pela C1 e registra o aceite manual dos termos v1 (contrato e tratamento de dados). */
	protected Clinica passo1() {
		return passo1("Clinica Aurora Sintetica", EMAIL_DA_CLINICA);
	}

	protected Clinica passo1(String nome, String email) {
		var r = http("POST", "/api/equipe/clientes", tokenDaEquipe(),
				mapa("nome", nome, "nicho", "estetica", "responsavel", mapa("nome", "Ana Silva", "email", email)));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		var c = new Clinica();
		var corpo = corpo(r);
		c.clienteId = corpo.get("cliente_id").asLong();
		c.usuarioId = corpo.get("usuario_id").asLong();
		c.login = corpo.get("login").asString();
		c.senhaTemporaria = corpo.get("senha_temporaria").asString();
		for (String documento : List.of("contrato-de-servico", "tratamento-de-dados", "termo-do-teste")) {
			var a = http("POST", "/api/equipe/clientes/" + c.clienteId + "/aceites", tokenDaEquipe(),
					mapa("documento", documento, "versao", "tratamento-de-dados".equals(documento) ? "3" : "4", "evidencia",
							"WhatsApp da Ju, 27/11 09:00 (sintetico)"));
			assertThat(status(a)).as(documento + " " + texto(a)).isEqualTo(201);
		}
		return c;
	}

	/** Passo 2 (so a entrada): o usuario da clinica entra com a senha temporaria, troca a senha e fica com a sessao dela. */
	protected void entrar(Clinica c) {
		var login = http("POST", "/api/auth/login", null, mapa("usuario", c.login, "senha", c.senhaTemporaria));
		assertThat(status(login)).as(texto(login)).isEqualTo(200);
		String provisorio = corpo(login).get("token").asString();
		var troca = http("POST", "/api/auth/senha", provisorio, mapa("senha_atual", c.senhaTemporaria, "senha_nova", SENHA_NOVA));
		assertThat(status(troca)).as(texto(troca)).isIn(200, 204);
		var de_novo = http("POST", "/api/auth/login", null, mapa("usuario", c.login, "senha", SENHA_NOVA));
		assertThat(status(de_novo)).as(texto(de_novo)).isEqualTo(200);
		c.token = corpo(de_novo).get("token").asString();
	}

	/** Passo 2: entrar e aceitar os termos de uso, a privacidade e o termo de risco da conexao (vigentes, v1). */
	protected void passo2(Clinica c) {
		entrar(c);
		var r = http("POST", "/api/conta/aceites", c.token, mapa("documentos", List.of(mapa("documento", "termos-de-uso", "versao", "4"),
				mapa("documento", "privacidade", "versao", "4"), mapa("documento", "termo-de-risco-da-conexao", "versao", "3"))));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
	}

	/** Passo 3: o usuario conecta o numero (Evolution falsa), escaneia o QR (a falsa passa a "open") e le o status. */
	protected void passo3(Clinica c) {
		c.instancia = "atend-c" + c.clienteId + "-1";
		var r = http("POST", "/api/numeros/conectar-novo", c.token, mapa("instancia", c.instancia, "apelido", "Recepcao"));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		c.numeroId = escalar(c.clienteId, Long.class, "SELECT id FROM numero WHERE instancia = ?", c.instancia);
		evo.instancia(c.instancia, "open", "55000000009" + c.clienteId + "@s.whatsapp.net");
		var s = httpGet("/api/numeros/" + c.numeroId + "/status", c.token);
		assertThat(status(s)).as(texto(s)).isEqualTo(200);
	}

	/** A equipe abre o acesso "ver como" em modo editar e devolve o token. */
	protected String acessoDaEquipe(Clinica c, String modo) {
		var r = http("POST", "/api/equipe/clientes/" + c.clienteId + "/acesso", tokenDaEquipe(), mapa("modo", modo, "motivo", "ensaio da primeira clinica"));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		return corpo(r).get("token").asString();
	}

	/** Passo 4: a equipe aplica o modelo de estetica ao numero (com o modelo completo do teste), liga a IA e o grupo interno. */
	protected void passo4(Clinica c) {
		c.tokenDeAcesso = acessoDaEquipe(c, "editar");
		var r = http("POST", "/api/atendimento/numeros/" + c.numeroId + "/modelo", c.tokenDeAcesso, mapa("nicho", "estetica", "sobrescrever", false));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		evo.corpoDosGrupos("[{\"id\":\"" + GRUPO_DA_CLINICA + "\",\"subject\":\"Equipe da clinica\"}]");
		// Spec I, I3/I4 (D7): o numero ja nasce com o modelo publicado (com marcadores) e a IA so responde com "Servicos e precos" preenchido; a clinica completa os textos
		// (aqui, com o modelo completo do teste)
		var campos = mapa("modo", "ia_primeiro", "grupo_interno_jid", GRUPO_DA_CLINICA);
		campos.put("mensagem_transferencia", textoDoModeloCompleto("mensagem_transferencia.txt"));
		configurar(c, campos);
		// U14: instrucoes e base so se editam em Configurar a IA (a rota do cliente), aqui pelo "ver como" da equipe
		var textos = mapa("instrucoes", textoDoModeloCompleto("instrucoes.md"));
		textos.put("informacoes", textoDoModeloCompleto("base.md"));
		var r2 = http("PUT", "/api/cliente/atendimento/" + c.numeroId, c.tokenDeAcesso, textos);
		assertThat(status(r2)).as(texto(r2)).isEqualTo(200);
	}

	private static String textoDoModeloCompleto(String arquivo) {
		try {
			return java.nio.file.Files.readString(java.nio.file.Path.of("src/test/resources/nichos-completos/estetica", arquivo));
		}
		catch (java.io.IOException e) {
			throw new java.io.UncheckedIOException(e);
		}
	}

	protected void configurar(Clinica c, Map<String, Object> campos) {
		var r = http("PUT", "/api/atendimento/numeros/" + c.numeroId + "/config", c.tokenDeAcesso, campos);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
	}

	/** Os envios da Evolution falsa por uma instancia, ao destino dado (so digitos ou JID). */
	protected List<String> enviosDe(String instancia, String jid) {
		return envios().stream().filter(e -> instancia.equals(e.instancia()) && (jid.equals(e.number()) || jid.replace(SUFIXO, "").equals(e.number())))
				.map(Enviado::text).toList();
	}

	/** Os passos 1 a 4 de uma clinica, ja com a IA ligada e o grupo interno. */
	protected Clinica ate4() {
		var c = passo1();
		passo2(c);
		passo3(c);
		passo4(c);
		return c;
	}

	/** O paciente escreve, o agendador vence e roda um ciclo com a resposta da IA mockada; devolve quantos pedidos o ciclo criou. */
	protected int pacienteEResposta(Clinica c, String jid, String id, String texto, String nome, Nuvem resposta) {
		PonteDasFalsas.nuvemRoteiro(resposta);
		pacienteDiz(c, jid, id, texto, nome);
		vencer();
		return rodarAgendador();
	}

	/** O paciente escreve pelo webhook da instancia da clinica e espera a mensagem gravar no cliente dela. */
	protected void pacienteDiz(Clinica c, String jid, String id, String texto, String nome) {
		long antes = escalar(c.clienteId, Long.class, "SELECT count(*) FROM mensagem WHERE jid = ?", jid);
		postar(c.instancia, msg(jid, id).texto(texto).push(nome));
		esperarAte(() -> escalar(c.clienteId, Long.class, "SELECT count(*) FROM mensagem WHERE jid = ?", jid) > antes, 15);
	}

	protected Long conversaDaClinica(Clinica c, String jid) {
		return noCliente(c.clienteId, j -> j.sql("SELECT id FROM conversa WHERE jid = ?").param(jid).query(Long.class).optional().orElse(null));
	}

	protected JsonNode json(MvcResult r) {
		return corpo(r);
	}
}
