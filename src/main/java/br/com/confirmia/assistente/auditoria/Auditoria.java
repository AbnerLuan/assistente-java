package br.com.confirmia.assistente.auditoria;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.locks.ReentrantLock;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.seguranca.Sessao;

/** painel_auditoria: o criado_em é a hora local do processo, em segundos, como o db.agora() do Python. */
@Component
public class Auditoria {

	private static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");

	private final JdbcClient jdbc;
	private final Clock relogio;
	private final ReentrantLock trava = new ReentrantLock();

	Auditoria(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	/**
	 * Registra a leitura, exceto se `dispensaSeRecente` e já há uma na janela; devolve se gravou.
	 * O lock serializa checagem + gravação (no Python o event loop faz isso) e as escritas na tabela.
	 */
	public boolean registrarLeitura(Sessao sessao, String metodo, String rota, String alvo, int status,
			boolean dispensaSeRecente, Duration janela) {
		trava.lock();
		try {
			if (dispensaSeRecente && leituraRecente(sessao, metodo, rota, janela)) {
				return false;
			}
			registrar(sessao, metodo, rota, alvo, status);
			return true;
		}
		finally {
			trava.unlock();
		}
	}

	/**
	 * A leitura do detalhe de uma conversa numa sessão de acesso da equipe (spec P, D17.4): no máximo uma linha por (quem acessa, conversa) na janela, conferida no banco (sem
	 * estado em memória), porque a tela consulta o detalhe a cada 10 s. A falha sobe: quem chama responde 500 sem o conteúdo.
	 */
	public void registrarLeituraDoAcesso(Sessao sessao, String metodo, String rota, String alvo, int status, Duration janela) {
		trava.lock();
		try {
			boolean jaTem = jdbc.sql(
					"SELECT 1 FROM painel_auditoria WHERE login = ? AND rota = ? AND metodo = ? AND alvo::text IS NOT DISTINCT FROM ?::text AND criado_em >= ? LIMIT 1")
					.params(sessao.login(), rota, metodo, alvo, agora(janela.negated())).query((rs, n) -> 1).optional().isPresent();
			if (!jaTem) {
				inserir(sessao, metodo, rota, alvo, status);
			}
		}
		finally {
			trava.unlock();
		}
	}

	public void registrar(Sessao sessao, String metodo, String rota, String alvo, int status) {
		trava.lock();
		try {
			inserir(sessao, metodo, rota, alvo, status);
		}
		finally {
			trava.unlock();
		}
	}

	/**
	 * A linha gravada dentro de uma transação de quem chama (a do VE: o "antes" de uma troca entra com ela). Não toma a trava: o pool tem uma conexão só,
	 * e quem já a segura esperar a trava de uma gravação que espera essa conexão seria um impasse. A gravação segue a conexão da transação.
	 */
	public void registrarNaTransacao(Sessao sessao, String metodo, String rota, String alvo, int status) {
		inserir(sessao, metodo, rota, alvo, status);
	}

	/**
	 * A linha de um membro da equipe na auditoria do cliente do contexto (spec F4, D10): {@code usuario_id NULL} e {@code login 'equipe:<login>'}, como toda escrita
	 * dele (o filtro "Administrador" da tela a acha). Quem chama liga o cliente acessado ({@code AcessosDaEquipe}).
	 */
	void registrarDaEquipe(String loginDoMembro, String metodo, String rota, String alvo, int status) {
		trava.lock();
		try {
			jdbc.sql("INSERT INTO painel_auditoria (usuario_id, login, metodo, rota, alvo, status, criado_em) VALUES (NULL, ?, ?, ?, ?, ?, ?)")
					.params(Sessao.PREFIXO_DA_EQUIPE + loginDoMembro, metodo, rota, alvo, status, agora(Duration.ZERO)).update();
		}
		finally {
			trava.unlock();
		}
	}

	private void inserir(Sessao sessao, String metodo, String rota, String alvo, int status) {
		jdbc.sql("INSERT INTO painel_auditoria (usuario_id, login, metodo, rota, alvo, status, criado_em) "
				+ "VALUES (?, ?, ?, ?, ?, ?, ?)")
				.params(sessao.usuarioId(), sessao.login(), metodo, rota, alvo, status, agora(Duration.ZERO))
				.update();
	}

	/** Há alguma leitura (manual ou auto) auditada deste usuário (null = o dono) na janela até agora? */
	public boolean leituraRecente(Sessao sessao, String metodo, String rota, Duration janela) {
		// IS NOT DISTINCT FROM: casa NULL com NULL (o dono) e valor com valor
		return jdbc.sql("SELECT 1 FROM painel_auditoria WHERE usuario_id IS NOT DISTINCT FROM ? AND rota = ? AND metodo = ? "
				+ "AND criado_em >= ? ORDER BY id DESC LIMIT 1")
				.params(sessao.usuarioId(), rota, metodo, agora(janela.negated()))
				.query((rs, n) -> 1)
				.optional()
				.isPresent();
	}

	private String agora(Duration deslocamento) {
		return LocalDateTime.now(relogio).plus(deslocamento).truncatedTo(ChronoUnit.SECONDS).format(SEGUNDOS);
	}
}
