package br.com.confirmia.assistente.base.teste;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.function.Function;

import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * Base dos testes da conta do cliente (spec C): perfil ATENDIMENTO, o membro {@code dono} da equipe (id 1, semeado a cada teste) e atalhos para criar um
 * cliente pela API, entrar nele e olhar o banco de um cliente (ou a camada da equipe) como dono do schema. Fica em {@code base/teste} (compartilhada) para os
 * testes de {@code conta}, {@code equipe} e {@code numeros} a usarem sem estender a base de outro módulo.
 */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste"})
public abstract class BaseDaConta extends TesteBase {

	/** Um cliente criado pela API da equipe, com a senha temporária que a resposta trouxe. */
	protected record ClienteCriado(long clienteId, long usuarioId, String login, String senha) {
	}

	/** O token do membro {@code dono} da equipe (id 1) na instalação dele. */
	protected String tokenDaEquipe() {
		long agora = relogio.instant().getEpochSecond();
		return assinar(CABECALHO, "{\"sub\":\"e:1\",\"v\":1,\"iat\":" + agora + ",\"exp\":" + (agora + 3600) + "}", SEGREDO);
	}

	protected String tokenDoUsuarioNoCliente(long usuarioId) {
		long agora = relogio.instant().getEpochSecond();
		return assinar(CABECALHO, "{\"sub\":\"u:" + usuarioId + "\",\"v\":1,\"iat\":" + agora + ",\"exp\":" + (agora + 3600) + "}", SEGREDO);
	}

	protected MvcResult enviar(String metodo, String url, String token, String corpo) {
		return enviar(metodo, url, token, corpo, Map.of());
	}

	protected MvcResult enviar(String metodo, String url, String token, String corpo, Map<String, String> cabecalhos) {
		var pedido = MockMvcRequestBuilders.request(org.springframework.http.HttpMethod.valueOf(metodo), url);
		if (token != null) {
			pedido.header("Authorization", "Bearer " + token);
		}
		cabecalhos.forEach(pedido::header);
		if (corpo != null) {
			pedido.contentType(MediaType.APPLICATION_JSON).content(corpo.getBytes(StandardCharsets.UTF_8));
		}
		// Fora do cliente que o teste liga: na produção o pedido chega a uma thread sem cliente e é o filtro que liga o do token
		return ForaDoContexto.chamar(() -> chamar(pedido));
	}

	protected MvcResult enviar(String metodo, String url, String token, Map<String, ?> corpo) {
		return enviar(metodo, url, token, JSON.writeValueAsString(corpo));
	}

	protected MvcResult obter(String url, String token) {
		return enviar("GET", url, token, (String) null);
	}

	protected static String json(Object... pares) {
		var mapa = new java.util.LinkedHashMap<String, Object>();
		for (int i = 0; i < pares.length; i += 2) {
			mapa.put((String) pares[i], pares[i + 1]);
		}
		return JSON.writeValueAsString(mapa);
	}

	protected static String corpoDoCliente(String nome, String nicho, String nomeDoResponsavel, String email) {
		return json("nome", nome, "nicho", nicho, "responsavel", Map.of("nome", nomeDoResponsavel, "email", email));
	}

	/** Cria o cliente pela API da equipe e confere o 201. */
	protected ClienteCriado criarCliente(String nome, String email) {
		var r = enviar("POST", "/api/equipe/clientes", tokenDaEquipe(), corpoDoCliente(nome, "estetica", "Responsável de " + nome, email));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		var c = corpo(r);
		return new ClienteCriado(c.get("cliente_id").asLong(), c.get("usuario_id").asLong(), c.get("login").asString(), c.get("senha_temporaria").asString());
	}

	/** Tira a troca de senha pendente do usuário (como dono do schema, no cliente dele): o teste não quer passar pela tela de troca. */
	protected void liberarDaTrocaDeSenha(ClienteCriado criado) {
		PostgresDeTeste.compartilhado().semearComoDono(criado.clienteId(), "UPDATE painel_usuario SET trocar_senha = false WHERE id = " + criado.usuarioId());
	}

	/** Uma consulta como dono do schema no cliente dado (o RLS forçado vale para ele). */
	protected <T> T noCliente(long cliente, Function<JdbcClient, T> consulta) {
		return consulta.apply(JdbcClient.create(PostgresDeTeste.compartilhado().comoDonoDoCliente(cliente)));
	}

	protected <T> T escalarNoCliente(long cliente, Class<T> tipo, String sql, Object... parametros) {
		return noCliente(cliente, j -> j.sql(sql).params(parametros).query(tipo).single());
	}

	protected java.util.List<Map<String, Object>> linhasNoCliente(long cliente, String sql, Object... parametros) {
		return noCliente(cliente, j -> j.sql(sql).params(parametros).query().listOfRows());
	}

	protected <T> T escalarNaCamada(Class<T> tipo, String sql, Object... parametros) {
		return naCamada(j -> j.sql(sql).params(parametros).query(tipo).single());
	}

	protected java.util.List<Map<String, Object>> linhasNaCamada(String sql, Object... parametros) {
		return naCamada(j -> j.sql(sql).params(parametros).query().listOfRows());
	}

	/** Uma consulta como dono do schema na camada da equipe. */
	protected <T> T naCamada(Function<JdbcClient, T> consulta) {
		return consulta.apply(JdbcClient.create(PostgresDeTeste.compartilhado().comoDonoNaCamada()));
	}

	protected static String detalhe(MvcResult r) {
		var detalhe = corpo(r).get("detail");
		return detalhe == null ? null : detalhe.isString() ? detalhe.asString() : detalhe.toString();
	}
}
