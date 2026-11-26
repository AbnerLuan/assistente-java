package br.com.confirmia.assistente.base.equipe;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

import br.com.confirmia.assistente.base.cliente.ClienteNaConexao;
import br.com.confirmia.assistente.base.seguranca.SenhaScrypt;
import br.com.confirmia.assistente.base.texto.PythonTexto;

/**
 * A recuperação do dono (spec F4, D8), sem Spring e sem subir a aplicação, dentro da jar e rodada na VPS por {@code deploy/vps/equipe.sh}:
 *
 * <pre>
 * java -cp assistente.jar -Dloader.main=br.com.confirmia.assistente.base.equipe.EquipeCli org.springframework.boot.loader.launch.PropertiesLauncher \
 *     redefinir-senha &lt;login&gt; | reativar &lt;login&gt; | criar-membro &lt;login&gt; [--nome &lt;nome&gt;]
 * </pre>
 *
 * Conecta como o <b>dono do schema</b> ({@code ASSISTENTE_DB_URL}, {@code ASSISTENTE_DB_DONO_USUARIO}, {@code ASSISTENTE_DB_DONO_SENHA}, do ambiente do serviço) e
 * abre a camada da equipe como a aplicação (o RLS forçado vale também para o dono do schema). A senha nova ou provisória vem só da <b>entrada padrão</b> (uma linha),
 * nunca de argumento, log ou arquivo; a saída diz só "senha redefinida para &lt;login&gt;" e a {@code versao_sessao} sobe (as sessões abertas caem).
 * Saída: 0 feito; 1 recusado ou falhou; 2 uso incorreto.
 */
public final class EquipeCli {

	private static final Pattern LOGIN_VALIDO = Pattern.compile("[a-z0-9._@-]{3,60}");
	private static final int MINIMO_SENHA = 10;
	private static final int MAXIMO_SENHA = 128;
	private static final int LIMITE_DA_ENTRADA = 4096;

	private EquipeCli() {
	}

	public static void main(String[] args) {
		System.exit(executar(args, System.getenv(), System.in, System.out, System.err));
	}

	/** O que o {@code main} faz, com o ambiente e as saídas injetados (os testes não passam por System.exit nem pelo ambiente do processo). */
	static int executar(String[] args, Map<String, String> ambiente, InputStream entrada, PrintStream saida, PrintStream erro) {
		if (args.length < 2) {
			return uso(erro);
		}
		String comando = args[0];
		String login = normalizar(args[1]);
		String nome = null;
		if (args.length == 4 && args[2].equals("--nome") && comando.equals("criar-membro")) {
			nome = args[3];
		}
		else if (args.length != 2) {
			return uso(erro);
		}
		if (!java.util.Set.of("redefinir-senha", "reativar", "criar-membro").contains(comando)) {
			return uso(erro);
		}
		if (login == null) {
			erro.println("Login inválido: de 3 a 60 caracteres (letras sem acento, dígitos e . _ @ -)");
			return 2;
		}
		String url = ambiente.get("ASSISTENTE_DB_URL");
		String usuario = ambiente.get("ASSISTENTE_DB_DONO_USUARIO");
		String senhaDoDono = ambiente.get("ASSISTENTE_DB_DONO_SENHA");
		if (url == null || url.isEmpty() || usuario == null || usuario.isEmpty() || senhaDoDono == null || senhaDoDono.isEmpty()) {
			erro.println("Faltam ASSISTENTE_DB_URL, ASSISTENTE_DB_DONO_USUARIO e ASSISTENTE_DB_DONO_SENHA no ambiente (o usuário dono do schema)");
			return 2;
		}
		// "reativar" não usa senha: fica vazia e nunca é lida
		String novaSenha = "";
		if (!comando.equals("reativar")) {
			String lida;
			try {
				lida = lerSenha(entrada);
			}
			catch (java.nio.charset.CharacterCodingException invalida) {
				erro.println("A entrada não é UTF-8 válido: digite a senha em UTF-8 (nada foi gravado)");
				return 2;
			}
			String problema = lida == null ? "Falta a senha na entrada padrão (uma linha)" : recusar(lida, login);
			if (lida == null || problema != null) {
				erro.println(problema);
				return 2;
			}
			novaSenha = lida;
		}
		var fonte = new PGSimpleDataSource();
		fonte.setUrl(url);
		fonte.setUser(usuario);
		fonte.setPassword(senhaDoDono);
		var equipe = new RepositorioDaEquipe(JdbcClient.create(ClienteNaConexao.envolver(fonte)), Clock.systemUTC());
		try {
			switch (comando) {
				case "redefinir-senha" -> {
					if (!equipe.redefinirSenha(login, SenhaScrypt.gerarHash(novaSenha))) {
						erro.println("Não existe membro da equipe com o login " + login);
						return 1;
					}
					saida.println("senha redefinida para " + login);
				}
				case "reativar" -> {
					if (!equipe.reativar(login)) {
						erro.println("Não existe membro da equipe com o login " + login);
						return 1;
					}
					saida.println("membro " + login + " reativado");
				}
				default -> {
					equipe.criarMembro(login, nome == null || nome.isBlank() ? login : nome.strip(), SenhaScrypt.gerarHash(novaSenha));
					saida.println("membro " + login + " criado (troca a senha no primeiro acesso)");
				}
			}
			return 0;
		}
		catch (DataIntegrityViolationException repetido) {
			erro.println("O login " + login + " já existe (como membro da equipe ou como usuário de um painel)");
			return 1;
		}
		catch (RuntimeException inesperada) {
			// Só a classe: a mensagem de uma exceção do driver pode citar a conexão
			erro.println("Falha inesperada: " + inesperada.getClass().getName());
			return 1;
		}
	}

	private static int uso(PrintStream erro) {
		erro.println("Uso: EquipeCli redefinir-senha <login> | reativar <login> | criar-membro <login> [--nome <nome>] (a senha vem pela entrada padrão)");
		return 2;
	}

	private static @Nullable String normalizar(String texto) {
		String limpo = PythonTexto.strip(texto).toLowerCase(Locale.ROOT);
		return LOGIN_VALIDO.matcher(limpo).matches() ? limpo : null;
	}

	/** A primeira linha da entrada, sem o fim de linha (espaços ficam: fazem parte da senha). Nula se vazia. */
	private static @Nullable String lerSenha(InputStream entrada) throws java.nio.charset.CharacterCodingException {
		try {
			// REPORT: byte que não é UTF-8 é recusado, nunca trocado por U+FFFD em silêncio (a senha gravada seria outra)
			String texto = StandardCharsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
					.onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
					.decode(java.nio.ByteBuffer.wrap(entrada.readNBytes(LIMITE_DA_ENTRADA + 1))).toString();
			int fim = texto.indexOf('\n');
			String linha = fim < 0 ? texto : texto.substring(0, fim);
			if (linha.endsWith("\r")) {
				linha = linha.substring(0, linha.length() - 1);
			}
			return linha.isEmpty() ? null : linha;
		}
		catch (IOException erro) {
			return null;
		}
	}

	/** O motivo (sem a senha) de a senha não servir, ou nulo. As regras são as da troca de senha do painel. */
	private static @Nullable String recusar(String senha, String login) {
		if (senha.indexOf('\0') >= 0) {
			return "A senha não pode ter o caractere NUL (o login do painel nunca a aceitaria)";
		}
		int tamanho = PythonTexto.tamanho(senha);
		if (tamanho < MINIMO_SENHA || tamanho > MAXIMO_SENHA) {
			return "A senha precisa ter de " + MINIMO_SENHA + " a " + MAXIMO_SENHA + " caracteres";
		}
		if (PythonTexto.casefold(PythonTexto.strip(senha)).equals(PythonTexto.casefold(login))) {
			return "A senha não pode ser igual ao login";
		}
		return null;
	}
}
