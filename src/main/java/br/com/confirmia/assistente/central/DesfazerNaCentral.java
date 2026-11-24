package br.com.confirmia.assistente.central;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

import br.com.confirmia.assistente.base.tempo.Monotonico;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.base.rede.UrlDoPython;
import tools.jackson.databind.JsonNode;

/**
 * O desfazer (central.py:475-566): por chave, ou o último registro. A reentrega do webhook da mesma mensagem não desfaz um segundo
 * registro: o resultado fica num mapa do processo (some num restart), com validade de 24 h pelo {@link Monotonico}. No Java duas
 * reentregas rodam de verdade em paralelo, então a reserva {@code EM_ANDAMENTO} é atômica.
 */
final class DesfazerNaCentral {

	private static final long VALIDADE_EM_NANOS = Duration.ofHours(24).toNanos();
	private static final Object EM_ANDAMENTO = new Object();
	private static final Object INCERTO = new Object();

	private record Memoria(long quando, Object estado) {
	}

	private final ClienteDaCentral cliente;
	private final Monotonico monotonico;
	private final Supplier<TurnoDaCentral> turnoAtual;
	private final Map<String, Memoria> desfeitos = new HashMap<>();

	DesfazerNaCentral(ClienteDaCentral cliente, Monotonico monotonico, Supplier<TurnoDaCentral> turnoAtual) {
		this.cliente = cliente;
		this.monotonico = monotonico;
		this.turnoAtual = turnoAtual;
	}

	private static String resultado(Map<String, Object> corpo) {
		String descricao = PyValor.texto(corpo.get("descricao"));
		if (descricao.isEmpty()) {
			descricao = "registro";
		}
		if (Boolean.TRUE.equals(corpo.get("jaDesfeito"))) {
			return "Já estava desfeito na Central: " + descricao + ".";
		}
		return "Desfeito na Central: " + descricao + ".";
	}

	String desfazer(JsonNode chaveDoModelo) {
		if (chaveDoModelo != null && !chaveDoModelo.isNull() && !chaveDoModelo.isString()) {
			throw new ErroCentral("A chave tem que ser o texto devolvido pela Central no lançamento.");
		}
		String chave = chaveDoModelo == null || chaveDoModelo.isNull() ? "" : PythonTexto.strip(chaveDoModelo.asString());
		if (!chave.isEmpty()) {
			// Pontos também codificados: "." e ".." virariam segmentos de caminho e sairiam de /registros/
			String segmento = UrlDoPython.quote(chave, "").replace(".", "%2E");
			var resposta = cliente.chamar("DELETE", "/registros/" + segmento, "/registros/{chave}", null, null, null, "desfeito", false);
			if (resposta.status() >= 400) {
				throw new ErroCentral(TextoDoErro.de(resposta.mapa(), resposta.status()));
			}
			return resultado(resposta.mapa());
		}
		return desfazerUltimo();
	}

	private String desfazerUltimo() {
		TurnoDaCentral turno = turnoAtual.get();
		if (turno != null && turno.desfazerIncerto) {
			throw new ErroCentral("O desfazer anterior pode ter sido feito; confira com central_resumo ou pergunte ao usuário "
					+ "antes de desfazer outro.");
		}
		String memoria = null;
		if (turno != null && turno.deterministico) {
			// Ordem do desfazer-último na resposta, como nas escritas: "desfaz os dois últimos" continua valendo
			turno.desfazeres++;
			memoria = turno.base + ":" + turno.desfazeres;
		}
		long agora = monotonico.nanos();
		Object estado = null;
		synchronized (desfeitos) {
			desfeitos.values().removeIf(m -> agora - m.quando() > VALIDADE_EM_NANOS);
			if (memoria != null) {
				Memoria presente = desfeitos.get(memoria);
				if (presente != null) {
					estado = presente.estado();
				}
				else {
					// Reservada antes do pedido: uma reentrega simultânea não chama a Central de novo
					desfeitos.put(memoria, new Memoria(agora, EM_ANDAMENTO));
				}
			}
		}
		if (memoria == null) {
			return pedirDesfazerUltimo();
		}
		if (estado != null) {
			// A reentrega também não pode seguir para um próximo desfazer neste turno
			if (estado == EM_ANDAMENTO) {
				marcarIncerto();
				return "Esta mesma mensagem já está sendo atendida: o desfazer desta mensagem ainda está em andamento; "
						+ "não desfaça outro sem conferir (central_resumo ou pergunte ao usuário).";
			}
			if (estado == INCERTO) {
				marcarIncerto();
				return "Um desfazer desta mesma mensagem ficou sem resposta da Central: pode ter sido desfeito; "
						+ "confira antes com central_resumo ou com o usuário, e não repita sem isso.";
			}
			return "Esta mesma mensagem já tinha sido atendida; nada novo foi desfeito. " + estado;
		}
		String resultado;
		try {
			resultado = pedirDesfazerUltimo();
		}
		catch (ErroIncerto incerto) {
			guardar(memoria, agora, INCERTO);
			throw incerto;
		}
		catch (ErroCentral recusa) {
			// 4xx (ou redirect): a Central não desfez nada, e a mensagem pode tentar de novo
			synchronized (desfeitos) {
				desfeitos.remove(memoria);
			}
			throw recusa;
		}
		catch (Throwable inesperado) {
			guardar(memoria, agora, INCERTO);
			throw inesperado;
		}
		guardar(memoria, agora, resultado);
		return resultado;
	}

	private void guardar(String memoria, long quando, Object estado) {
		synchronized (desfeitos) {
			desfeitos.put(memoria, new Memoria(quando, estado));
		}
	}

	private void marcarIncerto() {
		TurnoDaCentral turno = turnoAtual.get();
		if (turno != null) {
			turno.desfazerIncerto = true;
		}
	}

	private String pedirDesfazerUltimo() {
		ClienteDaCentral.Resposta resposta;
		try {
			resposta = cliente.chamar("POST", "/desfazer-ultimo", "/desfazer-ultimo", null, null, null, "desfeito", false);
			if (resposta.status() < 400) {
				// Depois de um 2xx a Central já desfez: falha daqui até o return também é incerta
				return resultado(resposta.mapa());
			}
		}
		catch (ErroCentral erro) {
			if (erro instanceof ErroIncerto) {
				marcarIncerto();
			}
			throw erro;
		}
		catch (Throwable inesperado) {
			marcarIncerto();
			throw inesperado;
		}
		// Fora do try: 4xx é definitivo, nada foi desfeito
		throw new ErroCentral(TextoDoErro.de(resposta.mapa(), resposta.status()));
	}
}
