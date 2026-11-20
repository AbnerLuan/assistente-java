package br.com.confirmia.assistente.central;

import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.canal.Canais;
import br.com.confirmia.assistente.canal.Envio;
import br.com.confirmia.assistente.central.DestinoDaRotina.Destino;
import br.com.confirmia.assistente.nucleo.LocksDeConversa;
import br.com.confirmia.assistente.nucleo.SoNoPerfil;
import br.com.confirmia.assistente.nucleo.TravasDeEnvio;

/**
 * Reserva e envia uma vez só (central.py:1171-1194 e :1358-1376, garantias 7 e 9): o lock da conversa, depois a trava de envio do
 * jid com o texto, só então a reserva no banco, e o envio pelo canal do número (que grava {@code mensagem_enviada} antes de voltar).
 * Interrupção no meio (desligamento) vale como o {@code CancelledError} do Python: a reserva fica como está e a interrupção segue.
 */
@Component
@Conditional(SoNoPerfil.Pessoal.class)
class EnvioDaRotina {

	private static final Logger log = LoggerFactory.getLogger(EnvioDaRotina.class);

	private final LocksDeConversa locks;
	private final TravasDeEnvio travas;
	private final Canais canais;

	EnvioDaRotina(LocksDeConversa locks, TravasDeEnvio travas, Canais canais) {
		this.locks = locks;
		this.travas = travas;
		this.canais = canais;
	}

	/**
	 * ENVIADO, FALHOU (não saiu: a reserva é desfeita), INCERTO (pode ter saído: a reserva fica) ou OCUPADO (outra volta reservou
	 * primeiro). {@code avisoDaExcecao} recebe o nome da exceção inesperada do canal.
	 */
	Desfecho enviar(Destino destino, String texto, BooleanSupplier reservar, Runnable marcarEnviado, Runnable liberar,
			String avisoDaExcecao) {
		var numero = destino.numero();
		String jid = destino.conversa().jid();
		return locks.comLock(numero.id(), jid, () -> travas.comTrava(jid, numero.id(), texto, () -> {
			// Reservado só com o lock na mão, logo antes do envio: cancelado na espera do lock (uma resposta longa na conversa),
			// nada fica reservado sem envio
			if (!reservar.getAsBoolean()) {
				return Desfecho.OCUPADO;
			}
			Desfecho resultado;
			try {
				Envio envio = canais.doNumero(numero).enviarTexto(jid, texto, destino.conversa().id());
				resultado = envio.ok() ? Desfecho.ENVIADO : envio.incerto() ? Desfecho.INCERTO : Desfecho.FALHOU;
			}
			catch (CancellationException interrompido) {
				throw interrompido;
			}
			catch (Exception erro) {
				if (Thread.currentThread().isInterrupted()) {
					throw new CancellationException("envio interrompido");
				}
				// A spec 08 não lança em falha de rede: uma exceção aqui é sempre incerta
				log.warn(avisoDaExcecao + erro.getClass().getSimpleName());
				resultado = Desfecho.INCERTO;
			}
			if (resultado == Desfecho.ENVIADO) {
				marcarEnviado.run();
			}
			else if (resultado == Desfecho.FALHOU) {
				liberar.run();
			}
			return resultado;
		}));
	}

	/** O estouro de inteiro que o sqlite3 do Python chama de {@code OverflowError}. */
	static final class OverflowError extends RuntimeException {

		OverflowError(String mensagem) {
			super(mensagem, null, false, false);
		}
	}

	/** O bind de texto com surrogate solto no sqlite3 do Python. */
	static final class UnicodeEncodeError extends RuntimeException {

		UnicodeEncodeError() {
			super("'utf-8' codec can't encode character: surrogates not allowed", null, false, false);
		}
	}

	/** O {@code type(e).__name__} do log do Python. */
	static String nomeDaExcecao(Throwable erro) {
		return erro instanceof OverflowError || erro instanceof ArithmeticException ? "OverflowError" : erro.getClass().getSimpleName();
	}
}
