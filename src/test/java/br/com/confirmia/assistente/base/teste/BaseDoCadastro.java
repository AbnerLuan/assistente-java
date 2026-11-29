package br.com.confirmia.assistente.base.teste;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Base dos testes do cadastro por e-mail (spec C, C2): a base da conta (ATENDIMENTO, dono da equipe) com a chave {@code cadastro-aberto} ligada e o carteiro falso no lugar do
 * provedor. O e-mail da equipe fica configurado para os avisos. Os limites de taxa ficam nos padrões da D16.
 */
@TestPropertySource(properties = {"assistente.conta.cadastro-aberto=true", "assistente.conta.email-da-equipe=equipe@exemplo.test",
		"assistente.email.segundo-plano=false"})
@Import(BaseDoCadastro.ConfigDoCarteiro.class)
public abstract class BaseDoCadastro extends BaseDaConta {

	@TestConfiguration
	public static class ConfigDoCarteiro {

		@Bean
		@Primary
		CarteiroFalso carteiroFalso() {
			return new CarteiroFalso();
		}
	}

	@Autowired
	protected CarteiroFalso carteiro;

	@BeforeEach
	void zerarOCarteiro() {
		carteiro.zerar();
	}

	protected static final String SENHA = "senha-do-cadastro-123";

	/** O corpo de um cadastro válido: só nome e e-mail (a senha e os aceites vêm na verificação). */
	protected static String cadastro(String email) {
		return json("nome", "Dra. Ana", "email", email);
	}

	/** Os dois aceites do cadastro na versão vigente. */
	protected static java.util.List<java.util.Map<String, String>> aceitesDoCadastro() {
		return java.util.List.of(java.util.Map.of("documento", "termos-de-uso", "versao", "2"), java.util.Map.of("documento", "privacidade", "versao", "2"));
	}

	protected MvcResult cadastrar(String email) {
		return enviar("POST", "/api/conta/cadastro", null, cadastro(email));
	}

	/** Um POST público do IP dado (o {@code getRemoteAddr} do pedido; em produção o Caddy o põe pelo X-Forwarded-For). */
	protected MvcResult postDeIp(String url, String corpo, String ip) {
		var pedido = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(url)
				.contentType(org.springframework.http.MediaType.APPLICATION_JSON)
				.content(corpo.getBytes(java.nio.charset.StandardCharsets.UTF_8)).with(r -> {
					r.setRemoteAddr(ip);
					return r;
				});
		return ForaDoContexto.chamar(() -> chamar(pedido));
	}

	protected MvcResult cadastrarDeIp(String email, String ip) {
		return postDeIp("/api/conta/cadastro", cadastro(email), ip);
	}

	/** Abre o link de verificação escolhendo a senha (a senha é de quem abre o link, não de quem se cadastrou). */
	protected MvcResult verificar(String token) {
		return verificar(token, SENHA);
	}

	protected MvcResult verificar(String token, String senha) {
		return enviar("POST", "/api/conta/verificar", null, json("token", token, "senha", senha, "aceites", aceitesDoCadastro()));
	}

	/** A verificação vinda de um IP (o dele vai no aceite). */
	protected MvcResult verificarDeIp(String token, String senha, String ip) {
		return postDeIp("/api/conta/verificar", json("token", token, "senha", senha, "aceites", aceitesDoCadastro()), ip);
	}

	/** Uma contagem de {@code cliente} como superusuário (o RLS da tabela só mostra o cliente da conexão aos outros papéis). */
	protected long contarClientes(String condicao) {
		return org.springframework.jdbc.core.simple.JdbcClient.create(PostgresDeTeste.compartilhado().comoSuperusuario())
				.sql("SELECT count(*) FROM public.cliente WHERE " + condicao).query(Long.class).single();
	}

	protected long clientesPendentes() {
		return contarClientes("situacao = 'pendente'");
	}
}
