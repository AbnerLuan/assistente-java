package br.com.confirmia.assistente.base.equipe.provisionamento;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.cliente.SessaoDaEquipe;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SenhaScrypt;

/**
 * O provisionamento do cliente (spec C, C1, D11, D12 e D22). {@link #criarPelaEquipe} cria o cliente, o primeiro usuário dele e o libera; {@link #liberar} é o
 * pedaço que a aprovação da C3 reaproveita (situação, permissões do responsável, quem aprovou, auditoria no cliente). A criação não cabe numa transação só (o
 * cliente se liga fora da transação e a camada da equipe é outra conexão): o cliente nasce {@code pendente}, e se qualquer passo falha ele vira {@code encerrado}
 * (a aplicação não apaga cliente), então nunca sobra um cliente ativo sem usuário. A senha temporária só existe na memória até a resposta: no banco vai o hash, e
 * nem a auditoria nem o log a levam.
 */
@Component
@EnableConfigurationProperties(PropriedadesDaConta.class)
public class Provisionamento {

	private static final Logger LOG = LoggerFactory.getLogger("assistente");
	private static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");
	private static final SecureRandom ALEATORIO = new SecureRandom();
	/** A rota que originou a criação, como a auditoria a grava no cliente novo. */
	static final String ROTA_DA_CRIACAO = "/api/equipe/clientes";

	/** O que a equipe recebe: os ids, o login e a senha temporária (mostrada uma vez). */
	public record ClienteCriado(long clienteId, long usuarioId, String login, String senhaTemporaria) {

		@Override
		public String toString() {
			return "ClienteCriado[clienteId=" + clienteId + ", usuarioId=" + usuarioId + "]";
		}
	}

	private final RepositorioDeAtivacao ativacoes;
	private final PropriedadesDaConta propriedades;
	private final JdbcClient jdbc;
	private final TransactionTemplate transacao;
	private final Clock relogio;

	Provisionamento(RepositorioDeAtivacao ativacoes, PropriedadesDaConta propriedades, JdbcClient jdbc, TransactionTemplate transacao, Clock relogio) {
		this.ativacoes = ativacoes;
		this.propriedades = propriedades;
		this.jdbc = jdbc;
		this.transacao = transacao;
		this.relogio = relogio;
	}

	/** Os nichos que a conta aceita (D9). */
	public java.util.List<String> nichos() {
		return propriedades.nichos();
	}

	/**
	 * Cria o cliente {@code nome}, a conta com o {@code nicho} e o primeiro usuário (login = {@code email}, {@code trocar_senha}), e o libera. {@code 409} se o login
	 * já é de um usuário de qualquer cliente ou da equipe (nada é criado nesse caso).
	 */
	public ClienteCriado criarPelaEquipe(String nome, String nicho, String nomeDoResponsavel, String email) {
		SessaoDaEquipe membro = ContextoDoCliente.equipe().orElseThrow(() -> new IllegalStateException("Só a sessão da equipe cria clientes"));
		if (loginEmUso(email)) {
			throw loginJaUsado();
		}
		String senha = gerarSenhaTemporaria();
		String hash = SenhaScrypt.gerarHash(senha);
		return ContextoDoCliente.naCamadaDaEquipe(() -> {
			long clienteId = ativacoes.criarCliente(nome);
			try {
				long usuarioId = ContextoDoCliente.entrarNoCliente(new IdDoCliente(clienteId), () -> criarUsuario(email, nomeDoResponsavel, hash));
				ativacoes.inserir(clienteId, usuarioId, nicho, "equipe", membro.membroId());
				liberar(clienteId, membro);
				LOG.info("Cliente {} criado pela equipe (usuário {})", clienteId, usuarioId);
				return new ClienteCriado(clienteId, usuarioId, email, senha);
			}
			catch (RuntimeException | Error falha) {
				desfazer(clienteId);
				throw falha;
			}
		});
	}

	/**
	 * Libera o cliente {@code pendente} (D11): dá ao responsável as permissões da D13, grava quem aprovou e quando, põe a linha na auditoria do cliente e muda a
	 * situação para {@code ativo}. {@code 409} se o cliente não está pendente. Roda na camada da equipe.
	 */
	public void liberar(long clienteId, SessaoDaEquipe membro) {
		ContextoDoCliente.naCamadaDaEquipe(() -> {
			var ativacao = ativacoes.porCliente(clienteId).orElseThrow(() -> new ErroHttp(404, "Cliente não encontrado"));
			if (!ativacoes.marcarAprovado(clienteId, membro.membroId())) {
				throw new ErroHttp(409, "O cliente já foi aprovado ou recusado");
			}
			try {
				ContextoDoCliente.entrarNoCliente(new IdDoCliente(clienteId), () -> {
					darPermissoesEAuditar(ativacao.responsavelUsuarioId(), clienteId, membro);
					return null;
				});
				if (!ativacoes.mudarSituacao(clienteId, "pendente", "ativo")) {
					throw new ErroHttp(409, "O cliente não está pendente");
				}
			}
			catch (RuntimeException | Error falha) {
				// Quem chamou pode tentar de novo: a marca de aprovação não fica sem a situação
				ativacoes.desmarcarAprovado(clienteId);
				throw falha;
			}
			return null;
		});
	}

	// --- no cliente ---

	private long criarUsuario(String login, String nome, String hash) {
		String momento = agora();
		try {
			Long id = transacao.execute(status -> jdbc.sql("INSERT INTO painel_usuario (login, nome, senha_hash, ativo, trocar_senha, criado_em, atualizado_em) "
					+ "VALUES (?, ?, ?, TRUE, TRUE, ?, ?) ON CONFLICT(login) DO NOTHING RETURNING id").params(login, nome, hash, momento, momento).query(Long.class)
					.optional().orElse(null));
			if (id == null) {
				throw loginJaUsado();
			}
			return id;
		}
		catch (DuplicateKeyException loginDeMembro) {
			// O gatilho da V10: um membro da equipe nasceu com este login entre a conferência e o INSERT
			throw loginJaUsado();
		}
	}

	private void darPermissoesEAuditar(long usuarioId, long clienteId, SessaoDaEquipe membro) {
		String momento = agora();
		transacao.executeWithoutResult(status -> {
			propriedades.grade().forEach((funcao, nivel) -> jdbc
					.sql("INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (?, ?, ?) ON CONFLICT(usuario_id, funcao) DO UPDATE SET nivel = excluded.nivel")
					.params(usuarioId, funcao, nivel).update());
			// Só o id do cliente: nunca a senha temporária nem o e-mail
			jdbc.sql("INSERT INTO painel_auditoria (usuario_id, login, metodo, rota, alvo, status, criado_em) VALUES (NULL, ?, 'POST', ?, ?, 201, ?)")
					.params(Sessao.PREFIXO_DA_EQUIPE + membro.login(), ROTA_DA_CRIACAO, "{\"cliente_id\": " + clienteId + "}", momento).update();
		});
	}

	// --- apoio ---

	/** O login já é de um usuário de qualquer cliente ou de um membro da equipe? As duas perguntas atravessam o RLS por função do resolvedor. */
	private boolean loginEmUso(String login) {
		return ContextoDoCliente.global(() -> jdbc.sql("SELECT cliente_do_login(?) IS NOT NULL OR login_da_equipe(?)").params(login, login).query(Boolean.class).single());
	}

	private void desfazer(long clienteId) {
		try {
			ativacoes.mudarSituacao(clienteId, "pendente", "encerrado");
		}
		catch (RuntimeException erro) {
			LOG.error("Cliente {} ficou pendente: a criação falhou e o encerramento também ({})", clienteId, erro.getClass().getSimpleName());
		}
	}

	private static ErroHttp loginJaUsado() {
		return new ErroHttp(409, "Já existe um usuário com esse login");
	}

	private String agora() {
		return LocalDateTime.now(relogio).truncatedTo(ChronoUnit.SECONDS).format(SEGUNDOS);
	}

	/** 16 caracteres de [A-Za-z0-9_-], com pelo menos uma maiúscula (nunca igual ao login, que é minúsculo): a mesma regra da senha provisória dos usuários. */
	private static String gerarSenhaTemporaria() {
		while (true) {
			byte[] bytes = new byte[12];
			ALEATORIO.nextBytes(bytes);
			String senha = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
			if (!senha.toLowerCase(Locale.ROOT).equals(senha)) {
				return senha;
			}
		}
	}
}
