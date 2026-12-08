package br.com.confirmia.assistente.base.cliente;

import java.io.PrintStream;
import java.util.Map;

import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.jdbc.core.simple.JdbcClient;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;

/**
 * O pré-voo do deploy (spec vistoria X3, DX3.1), sem Spring, sem servidor web e sem tarefas de fundo, dentro da jar e rodado pelo
 * {@code deploy/vps/atualizar-java.sh} com a imagem nova e o ambiente do serviço, <b>antes</b> de parar a versão que está no ar:
 *
 * <pre>
 * java -cp assistente.jar -Dloader.main=br.com.confirmia.assistente.base.cliente.PreVooCli org.springframework.boot.loader.launch.PropertiesLauncher
 * </pre>
 *
 * Faz o que a subida faz contra o banco, na mesma ordem e com o mesmo código: aplica as migrações pendentes do Flyway como o <b>dono</b> do schema
 * ({@link SchemaDoPostgres#aplicar}, o que {@code ConfiguracaoDoBanco} roda na subida) e roda a {@link ConferenciaDoIsolamento} como o <b>usuário da
 * aplicação</b> (ela confere inclusive que esse usuário não é superusuário nem tem {@code BYPASSRLS}). Uma tabela criada à mão sem RLS, que só
 * derrubaria a subida (e o rollback, que cai na mesma trava), reprova aqui e a versão no ar não é tocada.
 * <p>
 * O ambiente é o do serviço: {@code ASSISTENTE_DB_URL}, {@code ASSISTENTE_DB_USUARIO}, {@code ASSISTENTE_DB_SENHA}, {@code ASSISTENTE_DB_DONO_USUARIO} e
 * {@code ASSISTENTE_DB_DONO_SENHA}. Nenhuma senha vai para a saída. Saída: 0 aprovado; 1 reprovado (o motivo vai para o erro); 2 ambiente incompleto.
 */
public final class PreVooCli {

	private static final String[] VARIAVEIS = {"ASSISTENTE_DB_URL", "ASSISTENTE_DB_USUARIO", "ASSISTENTE_DB_SENHA", "ASSISTENTE_DB_DONO_USUARIO",
			"ASSISTENTE_DB_DONO_SENHA"};

	private PreVooCli() {
	}

	public static void main(String[] args) {
		System.exit(executar(System.getenv(), System.out, System.err));
	}

	/** O que o {@code main} faz, com o ambiente e as saídas injetados (os testes não passam por System.exit nem pelo ambiente do processo). */
	static int executar(Map<String, String> ambiente, PrintStream saida, PrintStream erro) {
		var faltam = new java.util.ArrayList<String>();
		for (String variavel : VARIAVEIS) {
			String valor = ambiente.get(variavel);
			if (valor == null || valor.isEmpty()) {
				faltam.add(variavel);
			}
		}
		if (!faltam.isEmpty()) {
			erro.println("Faltam no ambiente (o do serviço): " + String.join(", ", faltam));
			return 2;
		}
		String url = ambiente.get("ASSISTENTE_DB_URL");
		String usuarioApp = java.util.Objects.requireNonNull(ambiente.get("ASSISTENTE_DB_USUARIO"));
		try {
			var dono = new PGSimpleDataSource();
			dono.setUrl(url);
			dono.setUser(ambiente.get("ASSISTENTE_DB_DONO_USUARIO"));
			dono.setPassword(ambiente.get("ASSISTENTE_DB_DONO_SENHA"));
			int aplicadas = SchemaDoPostgres.aplicar(dono, usuarioApp);
			saida.println("Schema: " + aplicadas + " migração(ões) do Flyway aplicada(s)");

			var app = new PGSimpleDataSource();
			app.setUrl(url);
			app.setUser(usuarioApp);
			app.setPassword(ambiente.get("ASSISTENTE_DB_SENHA"));
			// Como o pool da aplicação (ConfiguracaoDoBanco): o texto sem tipo é lido pelo servidor, que decide o tipo
			app.setStringType("unspecified");
			new ConferenciaDoIsolamento(JdbcClient.create(ClienteNaConexao.envolver(app))).conferir();
			saida.println("pré-voo aprovado: schema aplicado e isolamento por cliente conferido");
			return 0;
		}
		catch (IllegalStateException conferencia) {
			// A mensagem é a da trava (tabela, política, função), escrita por nós, sem dado de linha nem conexão
			erro.println("pré-voo reprovado: " + conferencia.getMessage());
			return 1;
		}
		catch (RuntimeException inesperada) {
			// Só a classe: a mensagem de uma exceção do driver ou do Flyway pode citar a conexão ou o SQL
			erro.println("pré-voo reprovado: falha inesperada: " + inesperada.getClass().getName());
			return 1;
		}
	}
}
