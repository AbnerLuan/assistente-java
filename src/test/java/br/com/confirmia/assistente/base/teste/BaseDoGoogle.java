package br.com.confirmia.assistente.base.teste;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import jakarta.servlet.http.Cookie;

/**
 * Base dos testes do "Entrar com Google" (spec C, C4): a base do cadastro por e-mail (carteiro falso, ATENDIMENTO, dono da equipe) com a chave {@code google.ativo} ligada, o client id e o
 * segredo sintéticos e as três URLs do Google apontando para o {@link GoogleFalso} no loopback (porta efêmera). Os atalhos andam o fluxo como o navegador: {@code inicio} (guarda o
 * cookie), o Google "autoriza" (o falso emite o código e o {@code id_token}) e o {@code retorno}.
 */
@TestPropertySource(properties = {"assistente.conta.google.ativo=true", "assistente.conta.google.client-id=" + GoogleFalso.CLIENT_ID,
		"assistente.conta.google.client-secret=" + GoogleFalso.CLIENT_SECRET})
public abstract class BaseDoGoogle extends BaseDoCadastro {

	protected static final GoogleFalso GOOGLE = new GoogleFalso();
	protected static final String COOKIE = "__Host-dr_oauth";

	@DynamicPropertySource
	static void google(DynamicPropertyRegistry registro) {
		registro.add("assistente.conta.google.autorizacao-url", () -> GOOGLE.urlBase() + "/auth");
		registro.add("assistente.conta.google.token-url", () -> GOOGLE.urlBase() + "/token");
		registro.add("assistente.conta.google.jwks-url", () -> GOOGLE.urlBase() + "/jwks");
		registro.add("assistente.conta.google.prazo", () -> "3s");
	}

	@BeforeEach
	void zerarOGoogle() {
		GOOGLE.reiniciar();
	}

	/** O que o {@code inicio} devolveu: os parâmetros da URL do Google e o cookie. */
	protected record Inicio(Map<String, String> parametros, String cookie, MvcResult resposta) {

		public String state() {
			return parametros.get("state");
		}

		public String nonce() {
			return parametros.get("nonce");
		}

		public String desafio() {
			return parametros.get("code_challenge");
		}
	}

	protected Inicio iniciar() {
		var r = ForaDoContexto.chamar(() -> chamar(MockMvcRequestBuilders.get("/api/conta/google/inicio")));
		String local = r.getResponse().getHeader("Location");
		var parametros = new LinkedHashMap<String, String>();
		if (local != null && local.contains("?")) {
			for (String par : URI.create(local).getRawQuery().split("&")) {
				int igual = par.indexOf('=');
				parametros.put(par.substring(0, igual), URLDecoder.decode(par.substring(igual + 1), StandardCharsets.UTF_8));
			}
		}
		return new Inicio(parametros, valorDoCookie(r), r);
	}

	/** O valor do {@code Set-Cookie} do cookie do fluxo, ou nulo. */
	protected static String valorDoCookie(MvcResult r) {
		for (String cabecalho : r.getResponse().getHeaders("Set-Cookie")) {
			if (cabecalho.startsWith(COOKIE + "=")) {
				String valor = cabecalho.substring(COOKIE.length() + 1);
				return valor.substring(0, valor.indexOf(';'));
			}
		}
		return null;
	}

	protected MvcResult retornar(String code, String state, String cookie) {
		return retornarDeIp(code, state, cookie, "203.0.113.9");
	}

	protected MvcResult retornarDeIp(String code, String state, String cookie, String ip) {
		var pedido = MockMvcRequestBuilders.get("/api/conta/google/retorno").with(r -> {
			r.setRemoteAddr(ip);
			return r;
		});
		if (code != null) {
			pedido.param("code", code);
		}
		if (state != null) {
			pedido.param("state", state);
		}
		if (cookie != null) {
			pedido.cookie(new Cookie(COOKIE, cookie));
		}
		return ForaDoContexto.chamar(() -> chamar(pedido));
	}

	/** O fluxo inteiro até o retorno, com um {@code id_token} válido de {@code sub} e {@code email}. */
	protected MvcResult entrarComGoogle(String sub, String email) {
		return entrarComGoogle(sub, email, c -> {
		});
	}

	protected MvcResult entrarComGoogle(String sub, String email, Consumer<Map<String, Object>> ajuste) {
		var inicio = iniciar();
		String code = GOOGLE.autorizarCom(inicio.desafio(), sub, email, inicio.nonce(), relogio.instant(), ajuste);
		return retornar(code, inicio.state(), inicio.cookie());
	}

	/** O código de troca do fragmento do redirecionamento do retorno. */
	protected static String codigoDeTroca(MvcResult retorno) {
		String local = retorno.getResponse().getHeader("Location");
		if (local == null || !local.startsWith("/admin/conta/google#c=")) {
			throw new AssertionError("o retorno não levou à tela do Google: " + local);
		}
		String codigo = local.substring("/admin/conta/google#c=".length());
		VINCULOS.put(codigo, vinculoDoRetorno(retorno));
		return codigo;
	}

	/** O cookie {@code __Host-dr_troca} que o retorno gravou, por código: o navegador que fez o retorno o manda na troca. */
	private static final Map<String, String> VINCULOS = new java.util.concurrent.ConcurrentHashMap<>();
	protected static final String COOKIE_DA_TROCA = "__Host-dr_troca";

	protected MvcResult trocar(String codigo) {
		return trocarComCookie(codigo, null, VINCULOS.get(codigo));
	}

	protected MvcResult trocar(String codigo, java.util.List<Map<String, String>> aceites) {
		return trocarComCookie(codigo, aceites, VINCULOS.get(codigo));
	}

	protected MvcResult trocarDeIp(String codigo, String ip) {
		return postComCookie(json("codigo", codigo), ip, VINCULOS.get(codigo));
	}

	/** A troca com o cookie dado (nulo: sem cookie; outro valor: o de outro navegador). */
	protected MvcResult trocarComCookie(String codigo, java.util.List<Map<String, String>> aceites, String cookie) {
		return postComCookie(aceites == null ? json("codigo", codigo) : json("codigo", codigo, "aceites", aceites), "203.0.113.9", cookie);
	}

	private MvcResult postComCookie(String corpo, String ip, String cookie) {
		var pedido = MockMvcRequestBuilders.post("/api/conta/google/trocar").contentType(org.springframework.http.MediaType.APPLICATION_JSON)
				.content(corpo.getBytes(StandardCharsets.UTF_8)).with(r -> {
					r.setRemoteAddr(ip);
					return r;
				});
		if (cookie != null) {
			pedido.cookie(new Cookie(COOKIE_DA_TROCA, cookie));
		}
		return ForaDoContexto.chamar(() -> chamar(pedido));
	}

	/** O valor do cookie de vínculo que o retorno gravou, ou nulo. */
	protected static String vinculoDoRetorno(MvcResult retorno) {
		for (String cabecalho : retorno.getResponse().getHeaders("Set-Cookie")) {
			if (cabecalho.startsWith(COOKIE_DA_TROCA + "=") && !cabecalho.startsWith(COOKIE_DA_TROCA + "=;")) {
				String valor = cabecalho.substring(COOKIE_DA_TROCA.length() + 1);
				return valor.substring(0, valor.indexOf(';'));
			}
		}
		return null;
	}

	protected Instant agora() {
		return relogio.instant();
	}

	/** Uma conta já existente pelo cadastro por e-mail (identidade {@code email} verificada), o Google ainda não ligado. */
	protected record Conta(long clienteId, long usuarioId, String email) {
	}

	protected Conta contaPorEmail(String email) {
		cadastrar(email);
		var r = verificar(carteiro.tokenDoUltimo());
		if (status(r) != 200) {
			throw new AssertionError("a verificação não abriu a conta: " + texto(r));
		}
		long cliente = escalarNaCamada(Long.class, "SELECT cliente_id FROM equipe.ativacao WHERE origem = 'autocadastro' ORDER BY cliente_id DESC LIMIT 1");
		long usuario = escalarNoCliente(cliente, Long.class, "SELECT id FROM painel_usuario");
		return new Conta(cliente, usuario, email);
	}

	/** Liga um {@code sub} a um usuário, como se o Google já tivesse sido ligado antes. */
	protected void ligarGoogle(Conta conta, String sub) {
		PostgresDeTeste.compartilhado().semearComoDono(conta.clienteId(),
				"INSERT INTO identidade_do_usuario (usuario_id, tipo, valor, verificado_em, criado_em) VALUES (" + conta.usuarioId() + ", 'google', '" + sub
						+ "', now(), now())");
	}

	protected long identidadesDoGoogle(Conta conta) {
		return escalarNoCliente(conta.clienteId(), Long.class, "SELECT count(*) FROM identidade_do_usuario WHERE tipo = 'google'");
	}

	/** Todos os clientes do banco (como superusuário: o RLS da tabela só mostra o cliente da conexão aos outros papéis). */
	protected long totalDeClientes() {
		return contarClientes("true");
	}
}
