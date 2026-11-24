package br.com.confirmia.assistente.central;

import java.math.BigInteger;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.central.DestinoDaRotina.Destino;
import br.com.confirmia.assistente.base.tempo.FromIsoFormat;
import br.com.confirmia.assistente.base.config.SoNoPerfil;
import br.com.confirmia.assistente.central.infra.RepositorioDaCentral;

/**
 * A rotina dos lembretes das pendências (central.py:1081-1289, RN-103): a Central nunca envia mensagem, o assistente envia uma vez só,
 * sob o lock da conversa, e marca na Central. Uma volta ({@link #verificarUmaVez}) busca os lembretes vencidos, envia os novos ao
 * dono e marca. Só no PESSOAL.
 */
@Component
@Conditional(SoNoPerfil.Pessoal.class)
public class LembretesDaCentral {

	private static final Logger log = LoggerFactory.getLogger(LembretesDaCentral.class);
	static final int LIMITE_LEMBRETES_POR_HORA = 10;
	/** Uma reserva sem desfecho além deste prazo foi interrompida: o envio leva no máximo o timeout do canal. */
	static final int PRAZO_DE_UM_ENVIO = 300;
	private static final ZoneId FUSO = FusoDaCentral.SAO_PAULO;
	private static final DateTimeFormatter UTC_EM_SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss'+00:00'");
	private static final BigInteger MAIOR_ID = BigInteger.valueOf(Long.MAX_VALUE);

	private final ConfigDaCentral config;
	private final ClienteDaCentral cliente;
	private final RepositorioDaCentral repositorio;
	private final DestinoDaRotina destinos;
	private final EnvioDaRotina envios;

	LembretesDaCentral(ConfigDaCentral config, ClienteDaCentral cliente, RepositorioDaCentral repositorio, DestinoDaRotina destinos,
			EnvioDaRotina envios) {
		this.config = config;
		this.cliente = cliente;
		this.repositorio = repositorio;
		this.destinos = destinos;
		this.envios = envios;
	}

	private String semToken(String texto) {
		return SemToken.trocar(texto, config.token());
	}

	/** (id da pendência, lembrarEm) do item, com o lembrarEm normalizado para UTC: a mesma hora escrita de outro jeito não reenvia. */
	record Chave(BigInteger id, String lembrarEm) {
	}

	static Chave chaveDoLembrete(Object item) {
		if (!(item instanceof java.util.Map<?, ?>)) {
			return null;
		}
		var mapa = PyValor.mapa(item);
		Object id = mapa.get("id");
		String quando = PyValor.texto(mapa.get("lembrarEm"));
		if (!(id instanceof BigInteger inteiro) || inteiro.signum() <= 0 || quando.isEmpty()) {
			return null;
		}
		FromIsoFormat.Momento momento;
		try {
			momento = FromIsoFormat.ler(quando);
		}
		catch (IllegalArgumentException ilegivel) {
			return new Chave(inteiro, quando);
		}
		// A Central manda em UTC; sem fuso, vale o horário de São Paulo, como na criação. Fora de 1..9999 em UTC é o OverflowError
		LocalDateTime utc;
		if (momento.comFuso()) {
			utc = FromIsoFormat.noFuso(momento, ZoneOffset.UTC);
		}
		else {
			utc = momento.local().atZone(FUSO).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
			if (utc.getYear() < 1 || utc.getYear() > 9999) {
				throw new ArithmeticException("date value out of range");
			}
		}
		return new Chave(inteiro, utc.format(UTC_EM_SEGUNDOS));
	}

	static String textoDoLembrete(Object item) {
		var mapa = PyValor.mapa(item);
		String texto = PyValor.texto(mapa.get("texto"));
		if (texto.isEmpty()) {
			texto = PyValor.texto(mapa.get("titulo"));
		}
		if (texto.isEmpty()) {
			texto = "pendência da Central";
		}
		String observacao = PyValor.texto(mapa.get("observacao"));
		texto = "Lembrete: " + texto;
		return observacao.isEmpty() ? texto : texto + "\n" + observacao;
	}

	/** POST lembrete-enviado, sem Idempotency-Key e sem corpo. Falha só vai ao log: a próxima volta tenta marcar de novo. */
	private void marcarNaCentral(long pendenciaId, String lembrarEm) {
		ClienteDaCentral.Resposta resposta;
		try {
			resposta = cliente.chamar("POST", "/pendencias/" + pendenciaId + "/lembrete-enviado",
					"/pendencias/{id}/lembrete-enviado", null, null, null, null, false);
		}
		catch (ErroCentral erro) {
			log.warn("Lembrete da pendência " + pendenciaId + " enviado, mas não marcado na Central: " + semToken(erro.getMessage()));
			return;
		}
		int status = resposta.status();
		if (status == 404) {
			// A pendência foi apagada na Central: não volta mais na lista, e a reserva pode expirar
			log.warn("Lembrete da pendência " + pendenciaId + ": a Central não acha mais a pendência");
			repositorio.marcarLembreteNaCentral(pendenciaId, lembrarEm);
			return;
		}
		if (status >= 300) {
			log.warn("Lembrete da pendência " + pendenciaId + " enviado, mas não marcado na Central (HTTP " + status + "): "
					+ semToken(TextoDoErro.de(resposta.mapa(), status)));
			return;
		}
		repositorio.marcarLembreteNaCentral(pendenciaId, lembrarEm);
	}

	private Desfecho tratar(Destino destino, Object item, BigInteger id, String lembrarEm) {
		if (id.compareTo(MAIOR_ID) > 0) {
			// O sqlite3 do Python estoura no 64 bits; o Java confere o limite e falha o item com o mesmo nome
			throw new EnvioDaRotina.OverflowError("Python int too large to convert to SQLite INTEGER");
		}
		if (br.com.confirmia.assistente.base.texto.PythonTexto.temSurrogateSolto(lembrarEm)) {
			// O sqlite3 do Python não grava texto com surrogate solto: o item falha, como lá
			throw new EnvioDaRotina.UnicodeEncodeError();
		}
		long pendenciaId = id.longValueExact();
		var reserva = repositorio.lembrete(pendenciaId, lembrarEm);
		if (reserva != null) {
			if (reserva.enviadoEm() != null && !reserva.enviadoEm().isEmpty()) {
				// Enviado antes (a marcação falhou, ou o processo caiu antes dela): só marca
				marcarNaCentral(pendenciaId, lembrarEm);
				return Desfecho.MARCADO;
			}
			if (reserva.reservadoEm().compareTo(repositorio.ha(PRAZO_DE_UM_ENVIO)) < 0) {
				// Sem desfecho além do prazo de um envio: pode ter saído, e o lembrete sai no máximo uma vez: só marca
				log.warn("Lembrete da pendência " + pendenciaId + " reservado sem desfecho: marco na Central sem reenviar");
				marcarNaCentral(pendenciaId, lembrarEm);
				return Desfecho.MARCADO;
			}
			// Envio em andamento noutra volta: a próxima volta vê o desfecho
			return Desfecho.OCUPADO;
		}
		if (repositorio.lembretesReservadosDesde(repositorio.ha(3600)) >= LIMITE_LEMBRETES_POR_HORA) {
			return Desfecho.ADIADO;
		}
		Desfecho resultado = envios.enviar(destino, textoDoLembrete(item),
				() -> repositorio.reservarLembrete(pendenciaId, lembrarEm, destino.conversa().id()),
				() -> repositorio.marcarLembreteEnviado(pendenciaId, lembrarEm), () -> repositorio.liberarLembrete(pendenciaId, lembrarEm),
				"Lembrete da pendência " + pendenciaId + ": o envio falhou com ");
		if (resultado == Desfecho.FALHOU) {
			log.warn("Lembrete da pendência " + pendenciaId + " não foi enviado; tento de novo na próxima volta");
		}
		else if (resultado == Desfecho.INCERTO) {
			log.warn("Lembrete da pendência " + pendenciaId + " sem desfecho no envio (pode ter saído): não reenvio, só marco na Central");
		}
		if (resultado == Desfecho.ENVIADO || resultado == Desfecho.INCERTO) {
			marcarNaCentral(pendenciaId, lembrarEm);
		}
		return resultado;
	}

	/**
	 * Uma volta: busca os lembretes vencidos na Central, envia os novos ao dono e marca na Central. Devolve quantos foram enviados.
	 * Com {@code parar} ligado (desligamento), não começa outro item.
	 */
	public int verificarUmaVez(AtomicBoolean parar) {
		Destino destino = destinos.destino();
		if (destino == null) {
			return 0;
		}
		ClienteDaCentral.Resposta resposta;
		try {
			resposta = cliente.chamar("GET", "/pendencias/lembretes", "/pendencias/lembretes", null, null, null, null, false);
		}
		catch (ErroCentral erro) {
			log.warn("Lembretes da Central: " + semToken(erro.getMessage()));
			return 0;
		}
		if (resposta.status() >= 300) {
			log.warn("Lembretes da Central: HTTP " + resposta.status() + " (" + semToken(TextoDoErro.de(resposta.mapa(), resposta.status()))
					+ ")");
			return 0;
		}
		int enviados = 0;
		int adiados = 0;
		for (Object item : PyValor.lista(resposta.mapa().get("itens"))) {
			if (parar != null && parar.get()) {
				break;
			}
			Chave chave = chaveDoLembrete(item);
			if (chave == null) {
				destinos.avisarDeHoraEmHora("item", "Lembretes da Central: item sem id ou sem lembrarEm ignorado");
				continue;
			}
			Desfecho resultado;
			try {
				resultado = tratar(destino, item, chave.id(), chave.lembrarEm());
			}
			catch (CancellationException interrompido) {
				throw interrompido;
			}
			catch (Exception erro) {
				if (Thread.currentThread().isInterrupted()) {
					throw new CancellationException("volta interrompida");
				}
				// Um item com problema não segura os outros
				log.warn("Lembrete da pendência " + chave.id() + ": falha (" + EnvioDaRotina.nomeDaExcecao(erro) + "): "
						+ semToken(String.valueOf(erro.getMessage())));
				continue;
			}
			if (resultado == Desfecho.ENVIADO) {
				enviados++;
			}
			if (resultado == Desfecho.ADIADO) {
				adiados++;
			}
		}
		if (adiados > 0) {
			// A cada volta o mesmo excesso se repete: no log, uma vez por hora
			destinos.avisarDeHoraEmHora("limite", "Lembretes da Central: " + adiados + " adiado(s) para a próxima hora, limite de "
					+ LIMITE_LEMBRETES_POR_HORA + " por hora");
		}
		return enviados;
	}

}
