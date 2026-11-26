package br.com.confirmia.assistente.base.teste;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import tools.jackson.databind.JsonNode;

/**
 * Base dos testes do acesso da equipe a um cliente (spec F4, F4b): HTTP por MockMvc em thread sem cliente (como o pedido de produção), tokens do membro e do acesso
 * assinados aqui, e SQL como dono do schema na camada da equipe. O dono da semente (id 1, login {@code dono}) já está no banco; os clientes de teste são criados por quem
 * precisa deles (ids 2 em diante) e limpos pelo {@code PostgresDeTeste.limpar} do teste seguinte.
 */
public abstract class TesteDaEquipe extends TesteBase {

	protected static final long DONO_ID = 1;
	/** O hash scrypt da senha sintética dos membros dos testes (o login não é exercitado aqui). */
	protected static final String HASH = "scrypt$16384$8$1$AQIDBAUGBwgJCgsMDQ4PEA==$YhHCjuDqrsFWqvK5aBStudLELmXFQGmaTuEiEhOXfpA=";

	/** O token do membro na instalação dele ({@code e:<id>} com a versão). */
	protected String tokenDoMembro(long id, long versao) {
		return assinar(CABECALHO, "{\"sub\":\"e:" + id + "\",\"v\":" + versao + ",\"iat\":" + relogio.instant().getEpochSecond() + ",\"exp\":"
				+ expiraEm(Duration.ofHours(1)) + "}", SEGREDO);
	}

	protected String tokenDoDonoDaEquipe() {
		return tokenDoMembro(DONO_ID, 1);
	}

	/** Um token de acesso montado à mão (para os casos de quebra: acesso de outro membro, id que não existe, sem versão...). */
	protected String tokenDeAcessoCru(String sub, String versao, long acessoId, long exp) {
		return assinar(CABECALHO, "{\"sub\":\"" + sub + "\"" + (versao == null ? "" : ",\"v\":" + versao) + ",\"acs\":" + acessoId + ",\"iat\":"
				+ relogio.instant().getEpochSecond() + ",\"exp\":" + exp + "}", SEGREDO);
	}

	/** Cria um cliente (como dono, no cliente dele) com a situação dada. */
	protected static void criarCliente(long id, String nome, String situacao) {
		PostgresDeTeste.compartilhado().semearComoDono(id, "INSERT INTO cliente (id, nome, situacao) VALUES (" + id + ", '" + nome + "', '" + situacao + "')");
	}

	/** Um membro {@code equipe}, ativo, sem troca pendente. Devolve o id. */
	protected static long criarMembro(String login) {
		naCamada(
				"INSERT INTO equipe.membro (login, nome, senha_hash, papel, trocar_senha, criado_em, atualizado_em) VALUES ('" + login + "', '" + login + "', '"
						+ HASH + "', 'equipe', false, now(), now())");
		return Long.parseLong(naCamadaTexto("SELECT id FROM equipe.membro WHERE login = '" + login + "'"));
	}

	/** Roda como dono do schema, na camada da equipe (o RLS forçado vale para ele). */
	protected static void naCamada(String... comandos) {
		try (Connection c = PostgresDeTeste.compartilhado().comoDonoNaCamada().getConnection(); var s = c.createStatement()) {
			for (String comando : comandos) {
				s.execute(comando);
			}
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	protected static String naCamadaTexto(String consulta) {
		return texto(PostgresDeTeste.compartilhado().comoDonoNaCamada(), consulta);
	}

	/** Uma consulta como superusuário (passa por todo RLS): para conferir o que cada cliente tem. */
	protected static String comoSuperusuario(String consulta) {
		return texto(PostgresDeTeste.compartilhado().comoSuperusuario(), consulta);
	}

	private static String texto(javax.sql.DataSource fonte, String consulta) {
		try (Connection c = fonte.getConnection(); var s = c.createStatement(); var rs = s.executeQuery(consulta)) {
			return rs.next() ? rs.getString(1) : null;
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	protected static void comoSuperusuarioExecutar(String... comandos) {
		try (Connection c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement()) {
			for (String comando : comandos) {
				s.execute(comando);
			}
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	// --- HTTP, numa thread sem cliente ---

	protected MvcResult pedirFora(String metodo, String url, String token, String corpoJson) {
		return ForaDoContexto.chamar(() -> {
			var b = MockMvcRequestBuilders.request(HttpMethod.valueOf(metodo), url);
			if (token != null) {
				b.header("Authorization", "Bearer " + token);
			}
			if (corpoJson != null) {
				b.contentType("application/json").content(corpoJson.getBytes(StandardCharsets.UTF_8));
			}
			return mvc.perform(b).andReturn();
		});
	}

	protected MvcResult obterFora(String url, String token) {
		return pedirFora("GET", url, token, null);
	}

	protected MvcResult abrirAcesso(String tokenDoMembro, long clienteId, String modo, String motivo) {
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("modo", modo);
		if (motivo != null) {
			corpo.put("motivo", motivo);
		}
		return pedirFora("POST", "/api/equipe/clientes/" + clienteId + "/acesso", tokenDoMembro, JSON.writeValueAsString(corpo));
	}

	protected static String tokenDaResposta(MvcResult r) {
		return corpo(r).get("token").asString();
	}

	/** As claims do payload de um token (sem conferir a assinatura). */
	protected static JsonNode claims(String token) {
		return JSON.readTree(java.util.Base64.getUrlDecoder().decode(token.split("[.]")[1]));
	}

	protected static long acessoDoToken(String token) {
		JsonNode claims = JSON.readTree(java.util.Base64.getUrlDecoder().decode(token.split("[.]")[1]));
		return claims.get("acs").asLong();
	}

	protected static Map<String, Object> mapa(Object... pares) {
		var m = new LinkedHashMap<String, Object>();
		for (int i = 0; i < pares.length; i += 2) {
			m.put((String) pares[i], pares[i + 1]);
		}
		return m;
	}
}
