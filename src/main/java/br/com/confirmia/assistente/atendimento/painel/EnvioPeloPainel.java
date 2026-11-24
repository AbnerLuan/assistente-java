package br.com.confirmia.assistente.atendimento.painel;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.atendimento.ConversaDoModulo;
import br.com.confirmia.assistente.atendimento.EsperaDoLockDoEnvio;
import br.com.confirmia.assistente.atendimento.EstadoDaConversa;
import br.com.confirmia.assistente.canal.Canais;
import br.com.confirmia.assistente.canal.Envio;
import br.com.confirmia.assistente.canal.NumeroDoCanal;
import br.com.confirmia.assistente.base.concorrencia.ConversaOcupada;
import br.com.confirmia.assistente.base.concorrencia.LocksDeConversa;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.base.concorrencia.TravasDeEnvio;
import br.com.confirmia.assistente.numeros.banco.Numero;
import br.com.confirmia.assistente.numeros.banco.RepositorioDeNumeros;
import br.com.confirmia.assistente.base.whatsapp.Entrada;

/**
 * O envio de texto pelo painel (envio.py, spec 25), pelo número da conversa, como se o colaborador o digitasse no celular.
 * Ordem (garantias 7 e 9): lock da conversa (espera máxima) -> reserva da chave -> trava de envio do destino -> canal (que grava
 * {@code mensagem_enviada}) -> histórico e reserva numa transação -> solta o lock. O eco chega depois do registro e é ignorado.
 * At-most-once: falha certa apaga a reserva; falha incerta a mantém como {@code incerto}. O texto nunca é guardado fora de
 * {@code mensagem}: a reserva leva só o hash. O envio em massa (spec 16) usa {@link #enviarNaConversa}.
 */
@Component
@NoPerfilAtendimento
public class EnvioPeloPainel {

	private static final Logger log = LoggerFactory.getLogger(EnvioPeloPainel.class);

	static final int LIMITE_TEXTO = 10000;
	static final int POR_MINUTO = 20;
	/** Reserva 'enviando' há mais que isto: o processo caiu no meio, o envio é incerto. */
	static final int RESERVA_VENCE_S = 300;
	static final String ORIGEM = "painel_mensagem";
	private static final Pattern UUID_V4 = Pattern
			.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-4[0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}");

	/** Código da recusa -> status HTTP (a rota traduz; o corpo nunca leva o texto). */
	public static final Map<String, Integer> STATUS = Map.of("conversa_ocupada", 409, "em_andamento", 409, "chave_reutilizada", 409,
			"numero_indisponivel", 409, "conversa_nao_autorizada", 409, "limite", 429, "nao_enviada", 502);

	public static class Recusa extends RuntimeException {

		private final String codigo;

		public Recusa(String codigo) {
			super(codigo);
			this.codigo = codigo;
		}

		public String codigo() {
			return codigo;
		}
	}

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
	private final LocksDeConversa locks;
	private final TravasDeEnvio travas;
	private final Canais canais;
	private final EstadoDaConversa estado;
	private final RepositorioDeNumeros numeros;
	private final EsperaDoLockDoEnvio espera;

	EnvioPeloPainel(JdbcClient jdbc, Clock relogio, TransactionTemplate transacao, LocksDeConversa locks, TravasDeEnvio travas,
			Canais canais, EstadoDaConversa estado, RepositorioDeNumeros numeros, EsperaDoLockDoEnvio espera) {
		this.jdbc = jdbc;
		this.relogio = relogio;
		this.transacao = transacao;
		this.locks = locks;
		this.travas = travas;
		this.canais = canais;
		this.estado = estado;
		this.numeros = numeros;
		this.espera = espera;
	}

	// --- validação (estática, sem Spring) ---

	/** {@code validar_texto}: o texto sem as pontas, de 1 a 10.000 pontos de código, sem surrogate nem controle (menos \n e \t). */
	public static String validarTexto(Object bruto) {
		String texto = bruto instanceof String s ? PythonTexto.strip(s) : "";
		if (texto.isEmpty()) {
			throw new IllegalArgumentException("escreva a mensagem");
		}
		if (texto.codePointCount(0, texto.length()) > LIMITE_TEXTO) {
			throw new IllegalArgumentException("a mensagem passa de " + LIMITE_TEXTO + " caracteres");
		}
		for (int i = 0; i < texto.length();) {
			int c = texto.codePointAt(i);
			i += Character.charCount(c);
			int tipo = Character.getType(c);
			if (tipo == Character.SURROGATE) {
				throw new IllegalArgumentException("texto com caractere inválido (surrogate)");
			}
			if (tipo == Character.CONTROL && c != '\n' && c != '\t') {
				throw new IllegalArgumentException("texto com caractere de controle");
			}
		}
		return texto;
	}

	/** {@code validar_chave}: um UUID v4 canônico (maiúscula é aceita e volta em minúscula). */
	public static String validarChave(Object bruta) {
		if (!(bruta instanceof String chave) || !UUID_V4.matcher(chave).matches()) {
			throw new IllegalArgumentException("chave inválida: use um UUID v4");
		}
		return chave.toLowerCase(java.util.Locale.ROOT);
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

	// --- conferência ---

	private record Conferida(ConversaDoModulo conversa, Numero numero) {
	}

	/** Conversa e número lidos agora (decisão 7 da spec do Python). */
	private Conferida conferir(long conversaId) {
		record Linha(long id, long numeroId, String jid, String apelido, int autorizada, String tipoJid, String destinoTipo,
				String destinoModulo) {
		}
		Linha c = jdbc.sql("SELECT id, numero_id, jid, apelido, autorizada, tipo_jid, destino_tipo, destino_modulo FROM conversa "
				+ "WHERE id = ?").param(conversaId)
				.query((rs, i) -> new Linha(rs.getLong("id"), rs.getLong("numero_id"), rs.getString("jid"), rs.getString("apelido"),
						rs.getInt("autorizada"), rs.getString("tipo_jid"), rs.getString("destino_tipo"), rs.getString("destino_modulo")))
				.optional().orElse(null);
		if (c == null || !"individual".equals(c.tipoJid()) || c.autorizada() == 0 || !"MODULO".equals(c.destinoTipo())
				|| !EstadoDaConversa.NOME.equals(c.destinoModulo())) {
			throw new Recusa("conversa_nao_autorizada");
		}
		Numero numero = numeros.achar(c.numeroId()).orElse(null);
		if (numero == null || !numero.ativo() || "desconectado".equals(numero.status())) {
			throw new Recusa("numero_indisponivel");
		}
		return new Conferida(new ConversaDoModulo(c.id(), c.numeroId(), c.jid(), c.apelido(), true, c.destinoTipo(),
				c.destinoModulo()), numero);
	}

	/**
	 * Confere o número, segura o lock da conversa e a trava de envio, envia pelo canal do número e, com ok, chama
	 * {@code registrar(waMsgId)} ainda sob o lock. {@code reservar} (opcional) roda sob o lock, antes da trava de envio e do
	 * POST. Levanta {@link Recusa} ({@code conversa_ocupada} se o lock não veio no prazo; os demais códigos de {@link #STATUS}).
	 */
	public Envio enviarNaConversa(ConversaDoModulo conversa, Numero numero, String texto, Function<String, Long> registrar,
			Duration prazo, Runnable reservar) {
		// Sem lock: recusa logo o que já se sabe errado
		conferir(conversa.id());
		try {
			return locks.comLock(numero.id(), conversa.jid(), prazo, () -> {
				Conferida atual = conferir(conversa.id());
				if (reservar != null) {
					reservar.run();
				}
				return travas.comTrava(atual.conversa().jid(), atual.numero().id(), texto, () -> {
					Envio envio = canais.doNumero(doCanal(atual.numero()))
							.enviarTexto(atual.conversa().jid(), texto, atual.conversa().id());
					if (envio.ok()) {
						try {
							registrar.apply(envio.waMsgId());
						}
						catch (Exception falha) {
							// A mensagem saiu e o eco dela já está coberto por mensagem_enviada
							log.error("Atendimento: falha ao registrar o envio pelo painel na conversa {}", atual.conversa().id(),
									falha);
						}
					}
					return envio;
				});
			});
		}
		catch (ConversaOcupada ocupada) {
			throw new Recusa("conversa_ocupada");
		}
	}

	private static NumeroDoCanal doCanal(Numero n) {
		return new NumeroDoCanal(n.id(), n.instancia(), n.telefone(), n.botLid(), n.ativo(), n.status());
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
			throw new Recusa("chave_reutilizada");
		}
		if ("enviando".equals(linha.estado()) && vencida(linha.criadoEm())) {
			jdbc.sql("UPDATE atendimento_envio_painel SET estado = 'incerto', concluido_em = ? "
					+ "WHERE chave = ? AND estado = 'enviando'").params(agora(), chave).update();
			return new ResultadoPainel("incerto", true, null);
		}
		if ("enviando".equals(linha.estado())) {
			throw new Recusa("em_andamento");
		}
		return new ResultadoPainel(linha.estado(), true, linha.mensagemId());
	}

	private void limiteDoMinuto(long numeroId) {
		String desde = RelogioDoPainel.formatar(LocalDateTime.now(relogio).minusSeconds(60));
		long n = jdbc.sql("SELECT count(*) FROM atendimento_envio_painel WHERE numero_id = ? AND criado_em >= ?")
				.params(numeroId, desde).query(Long.class).single();
		if (n >= POR_MINUTO) {
			throw new Recusa("limite");
		}
	}

	/**
	 * A reserva da chave (idempotência, at-most-once) em volta de {@link #enviarNaConversa}. {@code texto} e {@code chave} já
	 * validados. {@code usuarioId} é nulo para o dono, que aparece como {@code login} {@code master}.
	 */
	public ResultadoPainel enviarPeloPainel(ConversaDoModulo conversa, Numero numero, String texto, String chave, Long usuarioId,
			String login) {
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
			limiteDoMinuto(numero.id());
			jdbc.sql("INSERT INTO atendimento_envio_painel (chave, conversa_id, numero_id, texto_sha256, usuario_id, login, "
					+ "estado, criado_em) VALUES (?, ?, ?, ?, ?, ?, 'enviando', ?) ON CONFLICT(chave) DO NOTHING")
					.params(chave, conversa.id(), numero.id(), sha, usuarioId, login, agora()).update();
		});

		Function<String, Long> registrar = waMsgId -> {
			var entrada = new Entrada(conversa.jid(), "individual", "", "", "texto", texto, waMsgId == null ? "" : waMsgId, null,
					null, null, true);
			try {
				gravado[0] = estado.registrarAtendente(conversa, numero.instancia(), entrada, ORIGEM,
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
			envio = enviarNaConversa(conversa, numero, texto, registrar, espera.espera(), reservar);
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
		throw new Recusa("nao_enviada");
	}
}
