package br.com.confirmia.assistente.base.cliente;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;

import javax.sql.DataSource;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.datasource.DelegatingDataSource;

/**
 * Aplica o cliente do contexto na <b>retirada</b> da conexão (spec F2, D2): {@code select set_config('app.tenant_id', ?, false)} toda vez que
 * entrega uma conexão ({@code ''} quando a operação é declaradamente global) e zera de novo ao devolvê-la. Como a retirada sempre sobrescreve, um
 * valor esquecido numa conexão do pool nunca chega ao pedido seguinte. Dentro de {@code @Transactional} a conexão é retirada uma vez e fica presa
 * à transação (o efeito é o de {@code SET LOCAL}); fora dela, cada comando retira e define.
 * <p>
 * Sem cliente no contexto e fora de {@link ContextoDoCliente#global}: {@link SemClienteNoContexto} antes de tocar no banco (D4). O banco fecha a
 * segunda camada ({@code app_cliente_atual()} nulo não casa linha).
 */
public final class ClienteNaConexao {

	private static final Logger LOG = LoggerFactory.getLogger(ClienteNaConexao.class);
	private static final String DEFINIR = "select set_config('app.tenant_id', ?, false)";

	private ClienteNaConexao() {
	}

	/**
	 * Para um pool de conexão própria, fora do {@link #envolver} e sem contexto (o gravador de logs, a recarga dos tokens de webhook): cada
	 * conexão física já nasce no cliente dado. Só o que precisa ler uma tabela de negócio usa; quem só toca tabela global não precisa.
	 */
	public static void fixarNoPool(com.zaxxer.hikari.HikariDataSource pool, IdDoCliente cliente) {
		String inicio = pool.getConnectionInitSql();
		String definir = "select set_config('app.tenant_id', '" + cliente.valor() + "', false)";
		pool.setConnectionInitSql(inicio == null || inicio.isBlank() ? definir : inicio + "; " + definir);
	}

	/** O {@code DataSource} que entrega conexões já no cliente do contexto; fecha o destino junto, se ele fecha. */
	public static DataSource envolver(DataSource destino) {
		return new DataSourceDoCliente(destino);
	}

	static final class DataSourceDoCliente extends DelegatingDataSource implements AutoCloseable {

		DataSourceDoCliente(DataSource destino) {
			super(destino);
		}

		@Override
		public Connection getConnection() throws SQLException {
			// Antes de tocar no pool: sem cliente, nada chega ao banco
			String valor = ContextoDoCliente.valorDaConexao();
			return comCliente(super.getConnection(), valor);
		}

		@Override
		public Connection getConnection(String usuario, String senha) throws SQLException {
			String valor = ContextoDoCliente.valorDaConexao();
			return comCliente(super.getConnection(usuario, senha), valor);
		}

		@Override
		public void close() throws Exception {
			if (getTargetDataSource() instanceof AutoCloseable fechavel) {
				fechavel.close();
			}
		}
	}

	private static Connection comCliente(Connection conexao, String valor) throws SQLException {
		try {
			definir(conexao, valor);
		}
		catch (SQLException | RuntimeException erro) {
			// Não entrega uma conexão que não sabe de quem é
			try {
				conexao.close();
			}
			catch (SQLException ignorado) {
				erro.addSuppressed(ignorado);
			}
			throw erro;
		}
		return (Connection) Proxy.newProxyInstance(ClienteNaConexao.class.getClassLoader(), new Class<?>[]{Connection.class}, (proxy, metodo, args) -> {
			if ("close".equals(metodo.getName()) && metodo.getParameterCount() == 0) {
				devolver(conexao);
				return null;
			}
			try {
				return metodo.invoke(conexao, args);
			}
			catch (InvocationTargetException erro) {
				throw erro.getCause();
			}
		});
	}

	private static void definir(Connection conexao, String valor) throws SQLException {
		try (PreparedStatement comando = conexao.prepareStatement(DEFINIR)) {
			comando.setString(1, valor);
			comando.execute();
		}
	}

	/** Zera o cliente e devolve ao pool; se o zerar falhar (conexão quebrada, transação abortada), a próxima retirada sobrescreve. */
	private static void devolver(Connection conexao) throws SQLException {
		@Nullable
		Throwable falha = null;
		try {
			if (!conexao.isClosed()) {
				definir(conexao, "");
			}
		}
		catch (SQLException | RuntimeException erro) {
			falha = erro;
		}
		if (falha != null) {
			LOG.debug("Não zerou o cliente da conexão ao devolvê-la ({}); a próxima retirada sobrescreve", falha.getClass().getSimpleName());
		}
		conexao.close();
	}
}
