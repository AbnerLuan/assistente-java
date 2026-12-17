package br.com.confirmia.assistente.base.equipe.provisionamento;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.email.ContadorDeEnvios;
import br.com.confirmia.assistente.base.erro.ErroHttp;

/**
 * Os limites de taxa do cadastro e a contagem dos e-mails enviados, no banco ({@code equipe.tentativa}, spec C, C2, D16 e D17; decisão 2 da fundação: nada em memória que impeça duas
 * instâncias). Cada fato é uma linha datada; o limite é a contagem das linhas da janela. A conferência e o registro são uma transação só, sob um lock por (tipo, chave): dois pedidos
 * ao mesmo tempo, mesmo em duas instâncias, nunca passam do limite. O IP e o e-mail entram só como HMAC. A conferência acontece <b>antes</b> do scrypt, que é o que custa CPU. Estourou: {@code 429}
 * com {@code Retry-After}.
 */
@Component
@EnableConfigurationProperties(PropriedadesDeTaxa.class)
public class LimitesDeTaxa implements ContadorDeEnvios {

	static final String CADASTRO_POR_IP = "cadastro_ip";
	static final String EMAIL_POR_ENDERECO = "email_endereco";
	static final String EMAIL_POR_IP = "email_ip";
	static final String CADASTRO_NO_DIA = "cadastro_dia";
	static final String EMAIL_ENVIADO = "email_enviado";
	static final String AVISO = "aviso";
	static final String CONVITE_POR_RESPONSAVEL = "convite_responsavel";
	static final String CONVITE_POR_CLIENTE_HORA = "convite_cliente_hora";
	static final String CONVITE_POR_CLIENTE_DIA = "convite_cliente_dia";
	static final String GOOGLE_RETORNO_POR_IP = "google_retorno_ip";
	static final String GOOGLE_TROCA_POR_IP = "google_troca_ip";
	static final String LEAD_POR_IP = "lead_ip";
	static final String LEAD_POR_NUMERO = "lead_numero";
	static final String LEAD_NO_DIA = "lead_dia";
	static final String LEAD_AVISO = "lead_aviso";
	private static final String TOTAL = "total";
	private static final Logger LOG = LoggerFactory.getLogger("assistente");

	private final JdbcClient jdbc;
	private final TransactionTemplate transacao;
	private final Clock relogio;
	private final HmacDeTaxa hmac;
	private final PropriedadesDeTaxa taxa;

	LimitesDeTaxa(JdbcClient jdbc, TransactionTemplate transacao, Clock relogio, HmacDeTaxa hmac, PropriedadesDeTaxa taxa) {
		this.jdbc = jdbc;
		this.transacao = transacao;
		this.relogio = relogio;
		this.hmac = hmac;
		this.taxa = taxa;
	}

	/** Um pedido de cadastro deste IP: até {@code cadastrosPorIpPorHora} por hora. Devolve o id da linha (para desfazer se o cadastro não sair). */
	long cadastroPorIp(String ip) {
		return tentar(CADASTRO_POR_IP, hmac.de(ip), taxa.cadastrosPorIpPorHora(), Duration.ofHours(1));
	}

	/** Um e-mail para este endereço (verificação, "já tem conta" ou redefinição): até {@code emailsPorEnderecoPorHora} por hora. */
	long emailPorEndereco(String email) {
		return tentar(EMAIL_POR_ENDERECO, hmac.de(email), taxa.emailsPorEnderecoPorHora(), Duration.ofHours(1));
	}

	/** Uma tentativa de convite deste responsável (spec E, D6), com sucesso ou não: até {@code convitesPorResponsavelPorHora} por hora, para a rota não servir de sonda de contas. */
	void convitePorResponsavel(long clienteId, long usuarioId) {
		tentar(CONVITE_POR_RESPONSAVEL, hmac.de(clienteId + ":" + usuarioId), taxa.convitesPorResponsavelPorHora(), Duration.ofHours(1));
		// E o teto do cliente todo (vários responsáveis não somam sondas): por hora e por dia
		tentar(CONVITE_POR_CLIENTE_HORA, hmac.de("cliente:" + clienteId), taxa.convitesPorClientePorHora(), Duration.ofHours(1));
		tentar(CONVITE_POR_CLIENTE_DIA, hmac.de("cliente:" + clienteId), taxa.convitesPorClientePorDia(), Duration.ofDays(1));
	}

	/** Um e-mail pedido deste IP: até {@code emailsPorIpPorHora} por hora. */
	long emailPorIp(String ip) {
		return tentar(EMAIL_POR_IP, hmac.de(ip), taxa.emailsPorIpPorHora(), Duration.ofHours(1));
	}

	/** Um retorno do Google deste IP (C4, D16): até {@code trocasDoGooglePorIpPorMinuto} por minuto (o retorno é o que grava o código de troca e gasta uma ida ao Google). */
	void retornoDoGoogle(String ip) {
		tentar(GOOGLE_RETORNO_POR_IP, hmac.de(ip), taxa.trocasDoGooglePorIpPorMinuto(), Duration.ofMinutes(1));
	}

	/** Uma troca do código do Google deste IP (C4, D16): até {@code trocasDoGooglePorIpPorMinuto} por minuto. Conferida antes do scrypt da senha aleatória do usuário novo. */
	void trocaDoGoogle(String ip) {
		tentar(GOOGLE_TROCA_POR_IP, hmac.de(ip), taxa.trocasDoGooglePorIpPorMinuto(), Duration.ofMinutes(1));
	}

	/** O teto de cadastros novos por dia (para o aviso à equipe). */
	int cadastrosPorDia() {
		return taxa.cadastrosPorDia();
	}

	/**
	 * Um cadastro novo no total do dia (pelo fuso do relógio): acima de {@code cadastrosPorDia}, {@code 503 cadastro_indisponivel} e um {@code WARN}. Devolve o id da linha.
	 */
	long cadastroNoDia() {
		try {
			return tentar(CADASTRO_NO_DIA, TOTAL, taxa.cadastrosPorDia(), Duration.between(inicioDoDia(), relogio.instant()).plusMillis(1));
		}
		catch (ErroHttp estourou) {
			LOG.warn("Limite diário de cadastros novos ({}) atingido", taxa.cadastrosPorDia());
			throw new ErroHttp(503, "cadastro_indisponivel");
		}
	}

	// --- os leads do site (spec LD, P5): nunca lançam, porque a rota pública responde 202 igual passando ou não do limite ---

	/** Um envio do formulário deste IP: até {@code leadsPorIpPorHora} por hora. {@code false} = estourou (nada se grava). */
	public boolean leadPorIp(String ip) {
		return cabe(LEAD_POR_IP, hmac.de(ip), taxa.leadsPorIpPorHora(), Duration.ofHours(1));
	}

	/** Um envio do formulário com este número (só o HMAC fica): até {@code leadsPorNumeroPorDia} por dia (24 h). */
	public boolean leadPorNumero(String whatsapp) {
		return cabe(LEAD_POR_NUMERO, hmac.de(whatsapp), taxa.leadsPorNumeroPorDia(), Duration.ofDays(1));
	}

	/** Um lead no total do dia (pelo fuso do relógio): até {@code leadsPorDia}. */
	public boolean leadNoDia() {
		return cabe(LEAD_NO_DIA, TOTAL, taxa.leadsPorDia(), Duration.between(inicioDoDia(), relogio.instant()).plusMillis(1));
	}

	/** Um aviso de lead novo por e-mail no dia (pelo fuso do relógio): até {@code leadsAvisosPorDia}; do seguinte em diante o lead grava, mas não sai e-mail (a cota é de todos os e-mails). */
	public boolean leadAviso() {
		return cabe(LEAD_AVISO, TOTAL, taxa.leadsAvisosPorDia(), Duration.between(inicioDoDia(), relogio.instant()).plusMillis(1));
	}

	/** O teto de leads por dia (para o aviso à equipe). */
	public int leadsPorDia() {
		return taxa.leadsPorDia();
	}

	private boolean cabe(String tipo, String chave, int limite, Duration janela) {
		try {
			tentar(tipo, chave, limite, janela);
			return true;
		}
		catch (ErroHttp estourou) {
			if (estourou.status() != 429) {
				throw estourou;
			}
			return false;
		}
	}

	private long tentar(String tipo, String chave, int limite, Duration janela) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> {
			Long id = transacao.execute(status -> {
				jdbc.sql("SELECT pg_advisory_xact_lock(hashtext(?))").param("taxa:" + tipo + ":" + chave).query().singleRow();
				OffsetDateTime agora = OffsetDateTime.now(relogio);
				Map<String, Object> dados = jdbc.sql("SELECT count(*) AS n, extract(epoch from min(criado_em)) AS primeira FROM equipe.tentativa "
						+ "WHERE tipo = ? AND chave = ? AND criado_em > ?").params(tipo, chave, agora.minus(janela)).query().singleRow();
				long usadas = ((Number) Objects.requireNonNull(dados.get("n"))).longValue();
				if (usadas >= limite) {
					double primeira = ((Number) Objects.requireNonNull(dados.get("primeira"))).doubleValue();
					long espera = Math.max(1, (long) Math.ceil(primeira + janela.toSeconds() - agora.toEpochSecond()));
					throw new ErroHttp(429, "Muitas tentativas: espere um pouco e tente de novo", Map.of("Retry-After", String.valueOf(espera)));
				}
				return jdbc.sql("INSERT INTO equipe.tentativa (tipo, chave, criado_em) VALUES (?, ?, ?) RETURNING id").params(tipo, chave, agora)
						.query(Long.class)
						.single();
			});
			return Objects.requireNonNull(id);
		});
	}

	// --- a contagem dos e-mails enviados (a cota do plano, D17) ---

	@Override
	public long enviadosDesde(Instant desde) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> jdbc.sql("SELECT count(*) FROM equipe.tentativa WHERE tipo = ? AND criado_em >= ?")
				.params(EMAIL_ENVIADO, OffsetDateTime.ofInstant(desde, relogio.getZone())).query(Long.class).single());
	}

	@Override
	public void registrarEnvio() {
		ContextoDoCliente.naCamadaDaEquipe(() -> jdbc.sql("INSERT INTO equipe.tentativa (tipo, chave, criado_em) VALUES (?, ?, ?)")
				.params(EMAIL_ENVIADO, TOTAL, OffsetDateTime.now(relogio)).update());
	}

	@Override
	public boolean marcarAviso(String periodo) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> {
			Boolean novo = transacao.execute(status -> {
				jdbc.sql("SELECT pg_advisory_xact_lock(hashtext(?))").param("aviso:" + periodo).query().singleRow();
				boolean jaTem = jdbc.sql("SELECT EXISTS (SELECT 1 FROM equipe.tentativa WHERE tipo = ? AND chave = ?)").params(AVISO, periodo)
						.query(Boolean.class)
						.single();
				if (!jaTem) {
					jdbc.sql("INSERT INTO equipe.tentativa (tipo, chave, criado_em) VALUES (?, ?, ?)").params(AVISO, periodo, OffsetDateTime.now(relogio))
							.update();
				}
				return !jaTem;
			});
			return Boolean.TRUE.equals(novo);
		});
	}

	private Instant inicioDoDia() {
		return LocalDate.now(relogio).atStartOfDay(relogio.getZone()).toInstant();
	}
}
