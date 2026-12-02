package br.com.confirmia.assistente.atendimento.painel;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.atendimento.ConversaDoModulo;
import br.com.confirmia.assistente.atendimento.EnvioNaConversa;
import br.com.confirmia.assistente.atendimento.EsperaDoLockDoEnvio;
import br.com.confirmia.assistente.atendimento.EstadoDaConversa;
import br.com.confirmia.assistente.canal.Envio;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.numeros.banco.Numero;
import br.com.confirmia.assistente.base.whatsapp.Entrada;

/**
 * O envio de texto pelo painel (envio.py, spec 25), pelo número da conversa, como se o colaborador o digitasse no celular.
 * Ordem (garantias 7 e 9): lock da conversa (espera máxima) -> reserva da chave -> trava de envio do destino -> canal (que grava
 * {@code mensagem_enviada}) -> histórico e reserva numa transação -> solta o lock. O eco chega depois do registro e é ignorado.
 * At-most-once: falha certa apaga a reserva; falha incerta a mantém como {@code incerto}. O texto nunca é guardado fora de
 * {@code mensagem}: a reserva leva só o hash. O envio em si (lock, trava, canal) é o {@link EnvioNaConversa}, que o envio em massa (spec 16) também usa.
 */
@Component
@NoPerfilAtendimento
public class EnvioPeloPainel {

	static final int POR_MINUTO = 20;
	/** Reserva 'enviando' há mais que isto: o processo caiu no meio, o envio é incerto. */
	static final int RESERVA_VENCE_S = 300;
	static final String ORIGEM = "painel_mensagem";

	/** O desfecho: {@code estado} é {@code enviado} ou {@code incerto}; {@code repetido} se a chave já tinha desfecho. */
	public record ResultadoPainel(String estado, boolean repetido, Long mensagemId) {
	}

	/** A chave já tem desfecho: sai da reserva sem enviar. */
	private static final class Concluido extends RuntimeException {

		private final ResultadoPainel resultado;

		Concluido(ResultadoPainel resultado) {
			super(null, null, false, false);
			this.resultado = resultado;
		}
	}

	private final JdbcClient jdbc;
	private final Clock relogio;
	private final TransactionTemplate transacao;
	private final EnvioNaConversa envioNaConversa;
	private final EstadoDaConversa estado;
	private final EsperaDoLockDoEnvio espera;

	EnvioPeloPainel(JdbcClient jdbc, Clock relogio, TransactionTemplate transacao, EnvioNaConversa envioNaConversa,
			EstadoDaConversa estado, EsperaDoLockDoEnvio espera) {
		this.jdbc = jdbc;
		this.relogio = relogio;
		this.transacao = transacao;
		this.envioNaConversa = envioNaConversa;
		this.estado = estado;
		this.espera = espera;
	}

	private static String sha256(String texto) {
		try {
			var bytes = MessageDigest.getInstance("SHA-256").digest(texto.getBytes(StandardCharsets.UTF_8));
			var sb = new StringBuilder();
			for (byte b : bytes) {
				sb.append(String.format("%02x", b));
			}
			return sb.toString();
		}
		catch (java.security.NoSuchAlgorithmException impossivel) {
			throw new IllegalStateException(impossivel);
		}
	}

	private String agora() {
		return RelogioDoPainel.agora(relogio);
	}

	// --- a reserva da chave ---

	private record Reserva(String chave, long conversaId, String textoSha256, String estado, Long mensagemId, String criadoEm) {
	}

	private boolean vencida(String criadoEm) {
		return Duration.between(LocalDateTime.parse(criadoEm), LocalDateTime.now(relogio))
				.compareTo(Duration.ofSeconds(RESERVA_VENCE_S)) > 0;
	}

	/** O desfecho da chave se ela já existe; Recusa se foi reaproveitada ou ainda está em andamento. */
	private ResultadoPainel daChave(String chave, long conversaId, String sha) {
		Reserva linha = jdbc.sql("SELECT chave, conversa_id, texto_sha256, estado, mensagem_id, criado_em "
				+ "FROM atendimento_envio_painel WHERE chave = ?").param(chave)
				.query((rs, i) -> new Reserva(rs.getString("chave"), rs.getLong("conversa_id"), rs.getString("texto_sha256"),
						rs.getString("estado"), rs.getObject("mensagem_id") == null ? null : rs.getLong("mensagem_id"),
						rs.getString("criado_em")))
				.optional().orElse(null);
		if (linha == null) {
			return null;
		}
		if (linha.conversaId() != conversaId || !linha.textoSha256().equals(sha)) {
			throw new EnvioNaConversa.Recusa("chave_reutilizada");
		}
		if ("enviando".equals(linha.estado()) && vencida(linha.criadoEm())) {
			jdbc.sql("UPDATE atendimento_envio_painel SET estado = 'incerto', concluido_em = ? "
					+ "WHERE chave = ? AND estado = 'enviando'").params(agora(), chave).update();
			return new ResultadoPainel("incerto", true, null);
		}
		if ("enviando".equals(linha.estado())) {
			throw new EnvioNaConversa.Recusa("em_andamento");
		}
		return new ResultadoPainel(linha.estado(), true, linha.mensagemId());
	}

	private void limiteDoMinuto(long numeroId) {
		String desde = RelogioDoPainel.formatar(LocalDateTime.now(relogio).minusSeconds(60));
		long n = jdbc.sql("SELECT count(*) FROM atendimento_envio_painel WHERE numero_id = ? AND criado_em >= ?")
				.params(numeroId, desde).query(Long.class).single();
		if (n >= POR_MINUTO) {
			throw new EnvioNaConversa.Recusa("limite");
		}
	}

	/**
	 * A reserva da chave (idempotência, at-most-once) em volta de {@link EnvioNaConversa#enviarNaConversa}. {@code texto} e {@code chave} já
	 * validados. {@code usuarioId} é nulo para o dono, que aparece como {@code login} {@code master}.
	 */
	public ResultadoPainel enviarPeloPainel(ConversaDoModulo conversa, Numero numero, String texto, String chave, @Nullable Long usuarioId,
			String login) {
		return enviar(conversa, numero.id(), numero.instancia(), texto, chave, usuarioId, login,
				(registrar, prazo, reservar) -> envioNaConversa.enviarNaConversa(conversa, numero, texto, registrar, prazo, reservar));
	}

	/**
	 * O mesmo envio, a partir só da conversa (o número e a instância são lidos aqui, e a conferência é a do {@link EnvioNaConversa}): é a entrada de quem não conhece o tipo do número, como o
	 * aviso do cancelamento da agenda.
	 */
	public ResultadoPainel enviarPeloPainel(ConversaDoModulo conversa, String texto, String chave, @Nullable Long usuarioId, String login) {
		String instancia = jdbc.sql("SELECT instancia FROM numero WHERE id = ?").param(conversa.numeroId()).query(String.class).optional()
				.orElseThrow(() -> new EnvioNaConversa.Recusa("numero_indisponivel"));
		return enviar(conversa, conversa.numeroId(), instancia, texto, chave, usuarioId, login,
				(registrar, prazo, reservar) -> envioNaConversa.enviarNaConversa(conversa.id(), texto, registrar, prazo, reservar));
	}

	/** Como o envio sai: com o número já lido, ou pelo id da conversa. */
	private interface Disparo {

		Envio enviar(Function<String, Long> registrar, Duration prazo, Runnable reservar);
	}

	private ResultadoPainel enviar(ConversaDoModulo conversa, long numeroId, String instancia, String texto, String chave, @Nullable Long usuarioId,
			String login, Disparo disparo) {
		String sha = sha256(texto);
		// Chave que já tem desfecho não precisa do lock (duplo clique, F5, rede que caiu)
		ResultadoPainel anterior = daChave(chave, conversa.id(), sha);
		if (anterior != null) {
			return anterior;
		}
		long[] gravado = new long[]{-1};

		Runnable reservar = () -> transacao.executeWithoutResult(status -> {
			// Sob o lock: um pedido com a mesma chave que esperou o lock vê o desfecho do primeiro
			ResultadoPainel ja = daChave(chave, conversa.id(), sha);
			if (ja != null) {
				throw new Concluido(ja);
			}
			limiteDoMinuto(numeroId);
			jdbc.sql("INSERT INTO atendimento_envio_painel (chave, conversa_id, numero_id, texto_sha256, usuario_id, login, "
					+ "estado, criado_em) VALUES (?, ?, ?, ?, ?, ?, 'enviando', ?) ON CONFLICT(tenant_id, chave) DO NOTHING")
					.params(java.util.Arrays.asList(chave, conversa.id(), numeroId, sha, usuarioId, login, agora())).update();
		});

		Function<String, Long> registrar = waMsgId -> {
			var entrada = new Entrada(conversa.jid(), "individual", "", "", "texto", texto, waMsgId == null ? "" : waMsgId, null,
					null, null, true);
			try {
				gravado[0] = estado.registrarAtendente(conversa, instancia, entrada, ORIGEM,
						mensagemId -> jdbc.sql("UPDATE atendimento_envio_painel SET estado = 'enviado', wa_msg_id = ?, "
								+ "mensagem_id = ?, concluido_em = ? WHERE chave = ?").params(waMsgId, mensagemId, agora(), chave)
								.update());
			}
			catch (RuntimeException falha) {
				// Saiu, mas o histórico não foi gravado: a reserva fica 'enviado', sem mensagem
				jdbc.sql("UPDATE atendimento_envio_painel SET estado = 'enviado', wa_msg_id = ?, concluido_em = ? WHERE chave = ?")
						.params(waMsgId, agora(), chave).update();
				throw falha;
			}
			return gravado[0];
		};

		Envio envio;
		try {
			envio = disparo.enviar(registrar, espera.espera(), reservar);
		}
		catch (Concluido c) {
			return c.resultado;
		}
		if (envio.ok()) {
			return new ResultadoPainel("enviado", false, gravado[0] < 0 ? null : gravado[0]);
		}
		if (envio.incerto()) {
			jdbc.sql("UPDATE atendimento_envio_painel SET estado = 'incerto', concluido_em = ? WHERE chave = ?")
					.params(agora(), chave).update();
			return new ResultadoPainel("incerto", false, null);
		}
		// Falha certa: a mensagem não saiu, a mesma chave pode tentar de novo
		jdbc.sql("DELETE FROM atendimento_envio_painel WHERE chave = ? AND estado = 'enviando'").param(chave).update();
		throw new EnvioNaConversa.Recusa("nao_enviada");
	}
}
