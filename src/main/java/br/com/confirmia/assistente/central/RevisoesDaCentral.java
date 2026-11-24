package br.com.confirmia.assistente.central;

import java.time.Clock;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.central.DestinoDaRotina.Destino;
import br.com.confirmia.assistente.base.tempo.Monotonico;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.base.config.SoNoPerfil;
import br.com.confirmia.assistente.central.infra.RepositorioDaCentral;

/**
 * A rotina das revisões do mês (central.py:1328-1491, spec 34, RN-110): a Central gera o texto, o assistente envia uma vez e marca.
 * Só consulta na janela das 08:00 às 21:59 de São Paulo e se passaram 600 s desde a última consulta deste processo (pelo
 * {@link Monotonico}).
 */
@Component
@Conditional(SoNoPerfil.Pessoal.class)
public class RevisoesDaCentral {

	private static final Logger log = LoggerFactory.getLogger(RevisoesDaCentral.class);
	private static final long INTERVALO_REVISOES_NANOS = 600L * 1_000_000_000L;
	private static final int LIMITE_REVISOES_POR_VOLTA = 3;
	private static final ZoneId FUSO = FusoDaCentral.SAO_PAULO;

	private record Revisao(String competencia, String geradaEm, String texto) {
	}

	private final ConfigDaCentral config;
	private final ClienteDaCentral cliente;
	private final RepositorioDaCentral repositorio;
	private final DestinoDaRotina destinos;
	private final EnvioDaRotina envios;
	private final Clock relogio;
	private final Monotonico monotonico;
	/** Monotônico da última consulta nesta execução (null: ainda não consultou). */
	private Long ultimaConsulta;

	RevisoesDaCentral(ConfigDaCentral config, ClienteDaCentral cliente, RepositorioDaCentral repositorio, DestinoDaRotina destinos,
			EnvioDaRotina envios, Clock relogio, Monotonico monotonico) {
		this.config = config;
		this.cliente = cliente;
		this.repositorio = repositorio;
		this.destinos = destinos;
		this.envios = envios;
		this.relogio = relogio;
		this.monotonico = monotonico;
	}

	private String semToken(String texto) {
		return SemToken.trocar(texto, config.token());
	}

	private boolean naJanela() {
		int hora = relogio.instant().atZone(FUSO).getHour();
		return hora >= 8 && hora < 22;
	}

	/** (competência, geradaEm, texto) do item, ou null se não der para enviar. A competência é conferida antes de ir ao caminho do POST. */
	private static Revisao chaveDaRevisao(Object item) {
		if (!(item instanceof java.util.Map<?, ?>)) {
			return null;
		}
		var mapa = PyValor.mapa(item);
		if (!(mapa.get("competencia") instanceof String competencia) || !ValoresDaCentral.competenciaValida(competencia)) {
			return null;
		}
		if (!(mapa.get("geradaEm") instanceof String gerada) || PythonTexto.strip(gerada).isEmpty()) {
			return null;
		}
		return new Revisao(competencia, PythonTexto.strip(gerada), mapa.get("texto") instanceof String t ? PythonTexto.strip(t) : "");
	}

	/** POST revisoes/{competencia}/enviada, sem Idempotency-Key e sem corpo. Falha só vai ao log. */
	private void marcarNaCentral(String competencia, String geradaEm) {
		ClienteDaCentral.Resposta resposta;
		try {
			resposta = cliente.chamar("POST", "/revisoes/" + competencia + "/enviada", "/revisoes/{competencia}/enviada", null, null,
					null, null, false);
		}
		catch (ErroCentral erro) {
			log.warn("Revisão " + competencia + " enviada, mas não marcada na Central: " + semToken(erro.getMessage()));
			return;
		}
		int status = resposta.status();
		if (status == 404) {
			// A revisão deixou de existir na Central: não volta mais na lista
			log.warn("Revisão " + competencia + ": a Central não acha mais a revisão");
			repositorio.marcarRevisaoNaCentral(competencia, geradaEm);
			return;
		}
		if (status >= 300) {
			log.warn("Revisão " + competencia + " enviada, mas não marcada na Central (HTTP " + status + "): "
					+ semToken(TextoDoErro.de(resposta.mapa(), status)));
			return;
		}
		repositorio.marcarRevisaoNaCentral(competencia, geradaEm);
	}

	private Desfecho tratar(Destino destino, Revisao revisao) {
		String competencia = revisao.competencia();
		String geradaEm = revisao.geradaEm();
		if (PythonTexto.temSurrogateSolto(geradaEm)) {
			throw new EnvioDaRotina.UnicodeEncodeError();
		}
		var reserva = repositorio.revisao(competencia, geradaEm);
		if (reserva != null) {
			if (reserva.enviadoEm() != null && !reserva.enviadoEm().isEmpty()) {
				marcarNaCentral(competencia, geradaEm);
				return Desfecho.MARCADO;
			}
			if (reserva.reservadoEm().compareTo(repositorio.ha(LembretesDaCentral.PRAZO_DE_UM_ENVIO)) < 0) {
				// Sem desfecho além do prazo de um envio: pode ter saído, e sai no máximo uma vez: só marca
				log.warn("Revisão " + competencia + " reservada sem desfecho: marco na Central sem reenviar");
				marcarNaCentral(competencia, geradaEm);
				return Desfecho.MARCADO;
			}
			// Envio em andamento noutra volta: a próxima consulta vê o desfecho
			return Desfecho.OCUPADO;
		}
		Desfecho resultado = envios.enviar(destino, revisao.texto(),
				() -> repositorio.reservarRevisao(competencia, geradaEm, destino.conversa().id()),
				() -> repositorio.marcarRevisaoEnviada(competencia, geradaEm), () -> repositorio.liberarRevisao(competencia, geradaEm),
				"Revisão " + competencia + ": o envio falhou com ");
		if (resultado == Desfecho.FALHOU) {
			log.warn("Revisão " + competencia + " não foi enviada; tento de novo na próxima consulta");
		}
		else if (resultado == Desfecho.INCERTO) {
			log.warn("Revisão " + competencia + " sem desfecho no envio (pode ter saído): não reenvio, só marco na Central");
		}
		if (resultado == Desfecho.ENVIADO || resultado == Desfecho.INCERTO) {
			marcarNaCentral(competencia, geradaEm);
		}
		return resultado;
	}

	/** Uma consulta às revisões pendentes: envia as novas ao dono e marca na Central. Devolve quantas foram enviadas. */
	public int verificarUmaVez(AtomicBoolean parar) {
		if (!naJanela()) {
			return 0;
		}
		long agora = monotonico.nanos();
		synchronized (this) {
			if (ultimaConsulta != null && agora - ultimaConsulta < INTERVALO_REVISOES_NANOS) {
				return 0;
			}
		}
		Destino destino = destinos.destino();
		if (destino == null) {
			return 0;
		}
		synchronized (this) {
			ultimaConsulta = agora;
		}
		ClienteDaCentral.Resposta resposta;
		try {
			resposta = cliente.chamar("GET", "/revisoes/pendentes", "/revisoes/pendentes", null, null, null, null, true);
		}
		catch (ErroCentral erro) {
			log.warn("Revisões da Central: " + semToken(erro.getMessage()));
			return 0;
		}
		if (resposta.status() >= 300) {
			log.warn("Revisões da Central: HTTP " + resposta.status() + " (" + semToken(TextoDoErro.de(resposta.mapa(), resposta.status()))
					+ ")");
			return 0;
		}
		if (!(resposta.corpo() instanceof List<?> corpo)) {
			log.warn("Revisões da Central: a resposta não é uma lista");
			return 0;
		}
		var itens = new ArrayList<Revisao>();
		for (Object item : corpo) {
			Revisao revisao = chaveDaRevisao(item);
			if (revisao == null) {
				destinos.avisarDeHoraEmHora("revisao_item",
						"Revisões da Central: item sem competência AAAA-MM ou sem geradaEm ignorado");
				continue;
			}
			itens.add(revisao);
		}
		// A Central já manda do mais antigo para o mais novo; garante a ordem aqui também (por ponto de código, como o sort do Python)
		itens.sort(Comparator.comparing(Revisao::competencia, PyValor.POR_PONTO_DE_CODIGO)
				.thenComparing(Revisao::geradaEm, PyValor.POR_PONTO_DE_CODIGO));
		int enviados = 0;
		int tentativas = 0;
		for (Revisao revisao : itens) {
			if (parar != null && parar.get()) {
				break;
			}
			if (revisao.texto().isEmpty()) {
				destinos.avisarDeHoraEmHora("revisao_vazia", "Revisão da Central veio sem texto: não enviada nem marcada");
				continue;
			}
			if (tentativas >= LIMITE_REVISOES_POR_VOLTA && repositorio.revisao(revisao.competencia(), revisao.geradaEm()) == null) {
				// O resto fica para a próxima consulta; só o envio novo conta no limite
				continue;
			}
			Desfecho resultado;
			try {
				resultado = tratar(destino, revisao);
			}
			catch (CancellationException interrompido) {
				throw interrompido;
			}
			catch (Exception erro) {
				if (Thread.currentThread().isInterrupted()) {
					throw new CancellationException("volta interrompida");
				}
				log.warn("Revisão " + revisao.competencia() + ": falha (" + EnvioDaRotina.nomeDaExcecao(erro) + "): "
						+ semToken(String.valueOf(erro.getMessage())));
				continue;
			}
			if (resultado == Desfecho.ENVIADO || resultado == Desfecho.FALHOU || resultado == Desfecho.INCERTO) {
				tentativas++;
			}
			if (resultado == Desfecho.ENVIADO) {
				enviados++;
			}
		}
		return enviados;
	}
}
