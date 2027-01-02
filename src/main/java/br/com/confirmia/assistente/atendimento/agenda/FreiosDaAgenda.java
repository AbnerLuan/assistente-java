package br.com.confirmia.assistente.atendimento.agenda;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.EnviosDaAgenda;
import br.com.confirmia.assistente.atendimento.envios.Sorteio;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * Os freios da mensagem ativa da agenda ao contato (D11): a única régua dos laços da agenda. A janela diária no fuso da agenda (padrão 08:00 às 20:00), o teto por número e dia, o
 * espaçamento aleatório de 45 a 180 s entre duas mensagens do número (guardado no banco e compartilhado com a retomada: a retomada enviada há menos de 45 s também segura a agenda) e a
 * pausa por falhas seguidas. A resposta a quem pediu (AG4) não espera o espaçamento.
 */
@Component
@EnableConfigurationProperties(PropriedadesDosEnviosDaAgenda.class)
@NoPerfilAtendimento
class FreiosDaAgenda {

	static final int ESPACO_MIN_S = 45;
	static final int ESPACO_MAX_S = 180;
	/** O recado e o aviso pedidos ao agente têm pressa (spec AGD): intervalo curto entre duas pessoas. */
	static final int ESPACO_MIN_DO_RECADO_S = 10;
	static final int ESPACO_MAX_DO_RECADO_S = 30;
	/** Falhas seguidas do número que o pausam, e por quanto tempo. */
	static final int FALHAS_PARA_PAUSAR = 3;
	static final Duration PAUSA_POR_FALHAS = Duration.ofMinutes(60);

	private final EnviosDaAgenda envios;
	private final JdbcClient jdbc;
	private final Sorteio sorteio;
	private final int tetoPorNumeroDia;
	private final LocalTime abre;
	private final LocalTime fecha;
	/** Só em memória: depois de um reinício nenhum recado sai sozinho. */
	private final Map<Long, Instant> proximoRecado = new ConcurrentHashMap<>();

	FreiosDaAgenda(EnviosDaAgenda envios, JdbcClient jdbc, Sorteio sorteio, PropriedadesDosEnviosDaAgenda propriedades) {
		this.envios = envios;
		this.jdbc = jdbc;
		this.sorteio = sorteio;
		this.tetoPorNumeroDia = propriedades.tetoPorNumeroDia();
		this.abre = propriedades.janelaInicio();
		this.fecha = propriedades.janelaFim();
	}

	/** Dentro da janela? Fora dela a mensagem espera: o varredor a manda quando abrir. */
	boolean dentroDaJanela(Instant agora, ZoneId fuso) {
		LocalTime hora = agora.atZone(fuso).toLocalTime();
		return !hora.isBefore(abre) && hora.isBefore(fecha);
	}

	/** A janela do dia já fechou (a partir do fim, até a meia-noite)? */
	boolean passouDaJanela(Instant agora, ZoneId fuso) {
		return !agora.atZone(fuso).toLocalTime().isBefore(fecha);
	}

	LocalTime abre() {
		return abre;
	}

	LocalTime fecha() {
		return fecha;
	}

	/** O número já chegou ao teto de mensagens ativas da agenda hoje (no fuso da agenda)? */
	boolean tetoAtingido(Instant agora, ZoneId fuso, long numeroId) {
		ZonedDateTime comeco = agora.atZone(fuso).toLocalDate().atStartOfDay(fuso);
		return envios.mensagensAoContatoDesde(numeroId, comeco.toInstant()) >= tetoPorNumeroDia;
	}

	/** O número está pausado por falhas seguidas? */
	boolean pausado(long numeroId, Instant agora) {
		var ate = envios.ritmoDoNumero(numeroId).pausadoAte();
		return ate != null && ate.isAfter(agora);
	}

	/** O número ainda espera o espaçamento: o próximo envio marcado no banco, ou uma mensagem ativa (da agenda ou da retomada) reservada há menos de 45 s. */
	boolean esperandoOEspacamento(long numeroId, Instant agora) {
		var proximo = envios.ritmoDoNumero(numeroId).proximoEnvioEm();
		if (proximo != null && proximo.isAfter(agora)) {
			return true;
		}
		Instant desde = agora.minusSeconds(ESPACO_MIN_S);
		return envios.enviouDesde(numeroId, desde) || retomadaDesde(numeroId, desde);
	}

	private boolean retomadaDesde(long numeroId, Instant desde) {
		return jdbc.sql("SELECT EXISTS (SELECT 1 FROM retomada_envio r JOIN conversa c ON c.id = r.conversa_id WHERE c.numero_id = ? AND r.reservada_em >= ? "
				+ "AND r.estado IN ('enviando', 'enviada', 'incerta'))").params(numeroId, java.time.OffsetDateTime.ofInstant(desde, java.time.ZoneOffset.UTC))
				.query(Boolean.class).single();
	}

	/**
	 * Reivindica a vez do número na volta (atômico no banco): sorteia o espaçamento e o marca como o próximo envio; só um dos laços que chegam juntos fica com ela. Devolve o próximo marcado (para
	 * {@link #devolverAVez}), ou nulo se outro laço chegou antes.
	 */
	@Nullable
	Instant reivindicarAVez(long numeroId, Instant agora) {
		Instant proximo = agora.plusSeconds(sorteio.randint(ESPACO_MIN_S, ESPACO_MAX_S));
		return envios.reivindicarVez(numeroId, agora, proximo) ? proximo : null;
	}

	/** O recado espera o intervalo dele, e não encosta numa outra mensagem ativa do número. Não espera os 45 a 180 s dos outros envios. */
	boolean esperandoParaORecado(long numeroId, Instant agora) {
		var proximo = proximoRecado.get(numeroId);
		// O limite de cima descarta uma marca deixada por um relógio que voltou
		if (proximo != null && proximo.isAfter(agora) && !proximo.isAfter(agora.plusSeconds(ESPACO_MAX_DO_RECADO_S))) {
			return true;
		}
		Instant desde = agora.minusSeconds(ESPACO_MIN_DO_RECADO_S);
		return envios.enviouDesde(numeroId, desde) || retomadaDesde(numeroId, desde);
	}

	/** Depois de um recado: marca o próximo dele e conta como as outras mensagens do número (pausa por falhas e espaçamento dos outros envios). */
	void depoisDoRecado(long numeroId, boolean ok, Instant agora) {
		proximoRecado.put(numeroId, agora.plusSeconds(sorteio.randint(ESPACO_MIN_DO_RECADO_S, ESPACO_MAX_DO_RECADO_S)));
		depoisDoEnvio(numeroId, ok, agora);
	}

	/** Nada saiu na volta: o número não espera por um espaçamento que não houve. */
	void devolverAVez(long numeroId, Instant proximo) {
		envios.devolverVez(numeroId, proximo);
	}

	/** Depois de uma mensagem do número: o próximo envio só daqui a 45 a 180 s (sorteados); três falhas seguidas pausam o número por uma hora. */
	void depoisDoEnvio(long numeroId, boolean ok, Instant agora) {
		Instant proximo = agora.plusSeconds(sorteio.randint(ESPACO_MIN_S, ESPACO_MAX_S));
		envios.registrarDesfechoDoNumero(numeroId, ok, proximo, FALHAS_PARA_PAUSAR, agora.plus(PAUSA_POR_FALHAS));
	}
}
