package br.com.confirmia.assistente.base.equipe;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.cliente.ModoDeAcesso;
import br.com.confirmia.assistente.base.cliente.SessaoDaEquipe;

/**
 * O acesso da equipe a um cliente (spec F4, F4b, D9 e D10): abrir, conferir e encerrar. Tudo na camada da equipe ({@code equipe.acesso}); a única entrada no cliente é o
 * caminho explícito {@link ContextoDoCliente#entrarNoCliente}, de dentro da camada, só para gravar a linha da auditoria dele. Nada em memória: encerrar é gravar
 * {@code encerrado_em}, e o vencimento é a hora gravada. Nenhum acesso existe sem a linha de abertura na auditoria do cliente: se a gravação falha, o acesso já
 * gravado é encerrado e a falha sobe.
 */
@Component
@EnableConfigurationProperties(AcessoProperties.class)
public class AcessosDaEquipe {

	/** A rota-modelo que a abertura grava na auditoria do cliente (spec F4, D10). */
	public static final String ROTA_DA_ABERTURA = "/api/equipe/clientes/{id}/acesso";
	/** A rota-modelo que o encerramento grava na auditoria do cliente. */
	public static final String ROTA_DO_ENCERRAMENTO = "/api/equipe/acessos/{id}";

	private static final Logger LOG = LoggerFactory.getLogger("assistente");
	// Os instantes saem como milissegundos desde a época: a borda do banco devolve data como texto no fuso da instalação, e aqui o fuso não pode importar
	private static final String COLUNAS = "id, membro_id, cliente_id, modo, motivo, (extract(epoch from aberto_em) * 1000)::bigint AS aberto_ms, "
			+ "(extract(epoch from expira_em) * 1000)::bigint AS expira_ms, (extract(epoch from encerrado_em) * 1000)::bigint AS encerrado_ms";
	private static final RowMapper<AcessoDaEquipe> MAPEADOR = (rs, i) -> new AcessoDaEquipe(rs.getLong("id"), rs.getLong("membro_id"), rs.getLong("cliente_id"),
			ModoDeAcesso.doAcesso(rs.getString("modo")), rs.getString("motivo"), Instant.ofEpochMilli(rs.getLong("aberto_ms")),
			Instant.ofEpochMilli(rs.getLong("expira_ms")), instante(rs));

	/** Um cliente da lista da equipe ({@code equipe.clientes()}). */
	public record ClienteDaLista(long id, String nome, String situacao) {
	}

	private final JdbcClient jdbc;
	private final Clock relogio;
	private final AcessoProperties propriedades;
	private final AuditoriaDoAcesso auditoria;

	public AcessosDaEquipe(JdbcClient jdbc, Clock relogio, AcessoProperties propriedades, AuditoriaDoAcesso auditoria) {
		this.jdbc = jdbc;
		this.relogio = relogio;
		this.propriedades = propriedades;
		this.auditoria = auditoria;
	}

	private static @Nullable Instant instante(java.sql.ResultSet rs) throws java.sql.SQLException {
		long ms = rs.getLong("encerrado_ms");
		return rs.wasNull() ? null : Instant.ofEpochMilli(ms);
	}

	/** Todos os clientes, de qualquer situação, por {@code id}: a lista da equipe. Só devolve algo dentro da camada (a função do banco confere). */
	public List<ClienteDaLista> clientes() {
		return ContextoDoCliente.naCamadaDaEquipe(() -> jdbc.sql("SELECT id, nome, situacao FROM equipe.clientes() ORDER BY id")
				.query((rs, i) -> new ClienteDaLista(rs.getLong("id"), rs.getString("nome"), rs.getString("situacao"))).list());
	}

	/**
	 * Abre o acesso do membro ao cliente (D9): confere que o cliente existe (qualquer situação), grava {@code equipe.acesso} e a linha da abertura na auditoria dele
	 * (D10), nessa ordem, e só então devolve o acesso (o token é de quem chama). Vazio se o cliente não existe. Falha ao gravar a auditoria: encerra o acesso gravado e
	 * relança.
	 */
	public Optional<AcessoDaEquipe> abrir(SessaoDaEquipe membro, long clienteId, ModoDeAcesso modo, @Nullable String motivo) {
		return abrir(membro, clienteId, modo, motivo, null);
	}

	/** Como {@link #abrir(SessaoDaEquipe, long, ModoDeAcesso, String)}, com um teto para o vencimento (o "passar a editar" nunca vai além do acesso que ele troca). */
	private Optional<AcessoDaEquipe> abrir(SessaoDaEquipe membro, long clienteId, ModoDeAcesso modo, @Nullable String motivo, @Nullable Instant teto) {
		if (modo == ModoDeAcesso.PROPRIO) {
			throw new IllegalArgumentException("O acesso é para ver ou para editar");
		}
		return ContextoDoCliente.naCamadaDaEquipe(() -> {
			String situacao = jdbc.sql("SELECT situacao_do_cliente(?)").param(clienteId).query(String.class).optional().orElse(null);
			if (situacao == null) {
				return Optional.<AcessoDaEquipe>empty();
			}
			Instant abertoEm = relogio.instant().truncatedTo(ChronoUnit.SECONDS);
			Instant expiraEm = abertoEm.plus(propriedades.validade());
			if (teto != null && teto.isBefore(expiraEm)) {
				expiraEm = teto;
			}
			// Sem motivo, a coluna fica nula (o CHECK do banco exige de 3 a 500 caracteres só no modo editar)
			long id = (motivo == null
					? jdbc.sql("INSERT INTO equipe.acesso (membro_id, cliente_id, modo, aberto_em, expira_em) VALUES (?, ?, ?, ?, ?) RETURNING id").params(
							membro.membroId(),
							clienteId, modo.valor(), em(abertoEm), em(expiraEm))
					: jdbc.sql("INSERT INTO equipe.acesso (membro_id, cliente_id, modo, motivo, aberto_em, expira_em) VALUES (?, ?, ?, ?, ?, ?) RETURNING id")
							.params(membro.membroId(), clienteId, modo.valor(), motivo, em(abertoEm), em(expiraEm)))
					.query(Long.class).single();
			try {
				ContextoDoCliente.entrarNoCliente(new IdDoCliente(clienteId),
						() -> {
							auditoria.registrar(membro.login(), "POST", ROTA_DA_ABERTURA, alvo(id), 201);
							return null;
						});
			}
			catch (RuntimeException falha) {
				try {
					encerrarNaCamada(id);
				}
				catch (RuntimeException aoEncerrar) {
					// A falha original é a que sobe; o acesso que ficou aberto vence na validade
					falha.addSuppressed(aoEncerrar);
					LOG.error("Falha também ao encerrar o acesso {} depois da falha da auditoria: o acesso fica aberto até expirar", id);
				}
				LOG.error("Falha ao gravar a auditoria da abertura do acesso {} (acesso encerrado)", id, falha);
				throw falha;
			}
			return Optional.of(new AcessoDaEquipe(id, membro.membroId(), clienteId, modo, motivo, abertoEm, expiraEm, null));
		});
	}

	/**
	 * O acesso se ainda vale agora: do membro do token, não encerrado e dentro da validade (a conferência a cada pedido, D9). Roda na camada, antes de haver contexto
	 * (é o filtro do cliente que o chama).
	 */
	public Optional<AcessoDaEquipe> vigente(long acessoId, long membroId) {
		Optional<AcessoDaEquipe> acesso = ContextoDoCliente
				.naCamadaDaEquipe(() -> jdbc.sql("SELECT " + COLUNAS + " FROM equipe.acesso WHERE id = ? AND membro_id = ?").params(acessoId, membroId)
						.query(MAPEADOR).optional());
		return acesso.filter(a -> a.vigenteEm(relogio.instant()));
	}

	/**
	 * Encerra o acesso do membro e grava o encerramento na auditoria do cliente (D10). Falso se o acesso não existe ou não é do membro. Um acesso que já estava
	 * encerrado responde como encerrado agora, sem outra linha na auditoria.
	 */
	public boolean encerrar(SessaoDaEquipe membro, long acessoId) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> {
			Optional<AcessoDaEquipe> acesso = jdbc.sql("SELECT " + COLUNAS + " FROM equipe.acesso WHERE id = ? AND membro_id = ?")
					.params(acessoId, membro.membroId())
					.query(MAPEADOR).optional();
			if (acesso.isEmpty()) {
				return false;
			}
			if (acesso.get().encerradoEm() != null || !encerrarNaCamada(acessoId)) {
				return true;
			}
			ContextoDoCliente.entrarNoCliente(new IdDoCliente(acesso.get().clienteId()), () -> {
				auditoria.registrar(membro.login(), "DELETE", ROTA_DO_ENCERRAMENTO, alvo(acessoId), 204);
				return null;
			});
			return true;
		});
	}

	/** O acesso da própria sessão de acesso, com o nome do cliente (a faixa do "ver como", spec Suporte, S3). */
	public record AcessoAtual(AcessoDaEquipe acesso, String clienteNome) {
	}

	/** O acesso da sessão de acesso, se ainda vigente, e o nome do cliente: tudo da camada da equipe, sem entrar no cliente. */
	public Optional<AcessoAtual> doProprioAcesso(SessaoDaEquipe membro) {
		long acessoId = acessoDaSessao(membro);
		return ContextoDoCliente.naCamadaDoProprioAcesso(() -> vigente(acessoId, membro.membroId()).map(a -> new AcessoAtual(a,
				jdbc.sql("SELECT nome FROM equipe.clientes() WHERE id = ?").param(a.clienteId()).query(String.class).optional().orElse(""))));
	}

	/**
	 * Encerra o próprio acesso da sessão de acesso (o "Encerrar" da faixa); a auditoria do cliente grava o encerramento. Falso se o acesso já estava encerrado (quem chega
	 * depois de outro encerramento não recebe um "sucesso" que não fez).
	 */
	public boolean encerrarOProprio(SessaoDaEquipe membro) {
		long acessoId = acessoDaSessao(membro);
		return ContextoDoCliente.naCamadaDoProprioAcesso(() -> reservarEEncerrar(membro, acessoId));
	}

	/** Reserva o encerramento (só uma chamada vence o {@code UPDATE} condicional) e, se venceu, grava o encerramento na auditoria do cliente. */
	private boolean reservarEEncerrar(SessaoDaEquipe membro, long acessoId) {
		Optional<AcessoDaEquipe> acesso = jdbc.sql("SELECT " + COLUNAS + " FROM equipe.acesso WHERE id = ? AND membro_id = ?")
				.params(acessoId, membro.membroId())
				.query(MAPEADOR).optional();
		if (acesso.isEmpty() || !encerrarNaCamada(acessoId)) {
			return false;
		}
		auditarEncerramento(membro, acesso.get());
		return true;
	}

	private void auditarEncerramento(SessaoDaEquipe membro, AcessoDaEquipe acesso) {
		ContextoDoCliente.entrarNoCliente(new IdDoCliente(acesso.clienteId()), () -> {
			auditoria.registrar(membro.login(), "DELETE", ROTA_DO_ENCERRAMENTO, alvo(acesso.id()), 204);
			return null;
		});
	}

	/**
	 * O "Passar a editar" (spec Suporte, S3, D9): a F4 não troca o modo de um acesso aberto. Reserva o {@code ver} primeiro, com um {@code UPDATE} condicional (só uma de duas
	 * chamadas simultâneas afeta a linha), e só então abre o {@code editar} no mesmo cliente, com o motivo e vencendo no máximo quando o {@code ver} venceria. Vazio se o
	 * {@code ver} já não estava aberto (perdeu a corrida ou foi encerrado): nada é aberto. Se a abertura do {@code editar} falha, o {@code ver} volta a valer e a falha sobe.
	 */
	public Optional<AcessoDaEquipe> passarParaEditar(SessaoDaEquipe membro, String motivo) {
		long acessoId = acessoDaSessao(membro);
		return ContextoDoCliente.naCamadaDoProprioAcesso(() -> {
			Optional<AcessoDaEquipe> atual = jdbc.sql("SELECT " + COLUNAS + " FROM equipe.acesso WHERE id = ? AND membro_id = ?")
					.params(acessoId, membro.membroId())
					.query(MAPEADOR).optional();
			if (atual.isEmpty() || !atual.get().vigenteEm(relogio.instant()) || !encerrarNaCamada(acessoId)) {
				return Optional.<AcessoDaEquipe>empty();
			}
			Optional<AcessoDaEquipe> novo;
			try {
				novo = abrir(membro, atual.get().clienteId(), ModoDeAcesso.EDITAR, motivo, atual.get().expiraEm());
			}
			catch (RuntimeException falha) {
				desfazerEncerramento(acessoId);
				throw falha;
			}
			if (novo.isEmpty()) {
				desfazerEncerramento(acessoId);
				return novo;
			}
			try {
				auditarEncerramento(membro, atual.get());
			}
			catch (RuntimeException falha) {
				LOG.error("Falha ao gravar o encerramento do acesso {} na auditoria (o de edição já vale)", acessoId, falha);
			}
			return novo;
		});
	}

	private void desfazerEncerramento(long acessoId) {
		try {
			jdbc.sql("UPDATE equipe.acesso SET encerrado_em = NULL WHERE id = ?").param(acessoId).update();
		}
		catch (RuntimeException falha) {
			LOG.error("Falha ao reabrir o acesso {} depois da falha ao abrir o de edição", acessoId, falha);
		}
	}

	private static long acessoDaSessao(SessaoDaEquipe membro) {
		if (membro.acessoId() == null) {
			throw new IllegalArgumentException("Só a sessão de acesso tem acesso atual");
		}
		return membro.acessoId();
	}

	private boolean encerrarNaCamada(long acessoId) {
		return jdbc.sql("UPDATE equipe.acesso SET encerrado_em = ? WHERE id = ? AND encerrado_em IS NULL").params(em(relogio.instant()), acessoId).update() > 0;
	}

	private static OffsetDateTime em(Instant instante) {
		return instante.atOffset(ZoneOffset.UTC);
	}

	private static String alvo(long acessoId) {
		return "{\"acesso_id\": " + acessoId + "}";
	}
}
