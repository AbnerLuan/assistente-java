package br.com.confirmia.assistente.base.cliente;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Descobre o cliente de uma operação a partir de uma fonte confiável, antes de haver cliente na conexão (spec F2, F2b, D9 e D10): o usuário do
 * token já conferido, o login, a instância da Evolution, a chave de retorno do gateway e o token da Central. As três primeiras consultas passam
 * pelas funções {@code SECURITY DEFINER} da V6, que só devolvem o id do cliente (ou nada); nunca por uma tabela de negócio, que o RLS fecha sem
 * cliente. Cada uma roda em {@link ContextoDoCliente#global} (as funções não dependem do cliente da conexão). O cliente nunca vem do pedido: nenhum
 * parâmetro, cabeçalho ou campo de corpo chega aqui como cliente, só a chave que o identifica (id do token, login, instância, chave).
 * <p>
 * A chave de retorno do gateway e o token da Central são, hoje, um por instalação: resolvem para o {@link ClienteDaInstalacao}. Chave por cliente é
 * da conta e do provisionamento (F4).
 */
@Component
public final class ResolvedorDoCliente {

	private final JdbcClient jdbc;
	private final ClienteDaInstalacao instalacao;

	ResolvedorDoCliente(JdbcClient jdbc, ClienteDaInstalacao instalacao) {
		this.jdbc = jdbc;
		this.instalacao = instalacao;
	}

	/** O cliente do usuário do painel ({@code sub} do token já conferido). Usuário que não existe: vazio. */
	public Optional<IdDoCliente> doUsuario(long usuarioId) {
		return consultar("select cliente_do_usuario(?)", usuarioId);
	}

	/** O cliente do usuário com este login (já normalizado), antes de conferir a senha. Login que não existe, nulo ou com NUL: vazio. */
	public Optional<IdDoCliente> doLogin(@Nullable String login) {
		if (login == null || !valido(login)) {
			return Optional.empty();
		}
		return consultar("select cliente_do_login(?)", login);
	}

	/** O cliente do número desta instância da Evolution (o nome é global). Instância desconhecida, nula ou com NUL: vazio. */
	public Optional<IdDoCliente> daInstancia(@Nullable String instancia) {
		if (instancia == null || !valido(instancia)) {
			return Optional.empty();
		}
		return consultar("select cliente_da_instancia(?)", instancia);
	}

	/**
	 * O cliente da chave de retorno do gateway: a chave é uma por instalação, então só vale a que é igual (em bytes e em tempo constante) à da
	 * instalação, e resolve para o cliente da instalação. Chave vazia, ausente ou diferente: vazio.
	 */
	public Optional<IdDoCliente> doTokenDoGateway(@Nullable String enviada, @Nullable String daInstalacao) {
		if (enviada == null || daInstalacao == null || enviada.isEmpty() || daInstalacao.isEmpty()) {
			return Optional.empty();
		}
		boolean confere = MessageDigest.isEqual(enviada.getBytes(StandardCharsets.UTF_8), daInstalacao.getBytes(StandardCharsets.UTF_8));
		return confere ? Optional.of(instalacao.id()) : Optional.empty();
	}

	/** O cliente da Central: o token dela é um por instalação (no PESSOAL, o dono). */
	public IdDoCliente daCentral() {
		return instalacao.id();
	}

	/** O cliente da sessão {@code master} ({@code ADMIN_PASSWORD}, e o passe entre painéis): o da instalação até a F4. */
	public IdDoCliente doMaster() {
		return instalacao.id();
	}

	private Optional<IdDoCliente> consultar(String sql, Object chave) {
		List<Long> linhas = ContextoDoCliente.global(() -> jdbc.sql(sql).param(chave).query(Long.class).list());
		if (linhas.isEmpty() || linhas.getFirst() == null) {
			return Optional.empty();
		}
		long id = linhas.getFirst();
		return id > 0 ? Optional.of(new IdDoCliente(id)) : Optional.empty();
	}

	/** Um texto sem NUL (o PostgreSQL recusa o byte 0 em texto: seria erro 500 onde a resposta é "não existe"). */
	private static boolean valido(@Nullable String texto) {
		return texto != null && texto.indexOf('\0') < 0;
	}
}
