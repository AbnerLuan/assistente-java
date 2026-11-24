package br.com.confirmia.assistente.atendimento;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.numeros.banco.Numero;
import br.com.confirmia.assistente.numeros.banco.RepositorioDeNumeros;

/**
 * As conferências do envio (só leitura): o que mudou na conversa desde que o pedido foi feito. Chamadas sob o lock da conversa, antes
 * de cada mensagem, e uma vez antes do "digitando" (sem lock) para o cliente não ver "digitando…" à toa.
 */
@Component
@NoPerfilAtendimento
public class ConferenciaDoEnvio {

	private final RepositorioDePedidos pedidos;
	private final EstadoDaConversa estado;
	private final ConfigDoAtendimento configs;
	private final Modos modos;
	private final RepositorioDeNumeros numeros;
	private final ReservasDaHora reservas;

	ConferenciaDoEnvio(RepositorioDePedidos pedidos, EstadoDaConversa estado, ConfigDoAtendimento configs, Modos modos,
			RepositorioDeNumeros numeros, ReservasDaHora reservas) {
		this.pedidos = pedidos;
		this.estado = estado;
		this.configs = configs;
		this.modos = modos;
		this.numeros = numeros;
		this.reservas = reservas;
	}

	/** As mensagens da IA da última hora já gravadas e as reservadas por envios em curso. */
	int respostasNaHora(long numeroId) {
		return estado.respostasNaUltimaHora(numeroId) + reservas.reservadas(numeroId);
	}

	/** Número desativado (o webhook ignora tudo dele) ou desconectado: a IA não responde às cegas por ele. */
	static boolean numeroParado(Numero numero) {
		return numero == null || !numero.ativo() || "desconectado".equals(numero.status());
	}

	/**
	 * Conferido sob o lock antes de cada mensagem: o painel, o comando e o bloqueio mudam o estado e o modo sem o lock da conversa,
	 * então uma mudança feita enquanto uma mensagem saía vale a partir da seguinte.
	 */
	String motivoDoEstado(long conversaId, long numeroId) {
		EstadoDaConversa.LinhaDeEstado atual = estado.linha(conversaId);
		if (atual == null || !"ia".equals(atual.estado())) {
			return "estado_mudou";
		}
		if (!modos.real(configs.config(numeroId).modo())) {
			return "modo_mudou";
		}
		if (numeroParado(numeros.achar(numeroId).orElse(null))) {
			return "numero_inativo";
		}
		return null;
	}

	/**
	 * Passo 7, sob o lock: o que mudou desde o pedido, pelos ids de mensagem (o agora tem resolução de segundos e não desempata). null =
	 * pode enviar. A mensagem do atendente também muda o estado: por isso é conferida antes. Com {@code aEnviar} > 0 (responder), o
	 * limite por hora é conferido de novo com as mensagens do pedido.
	 */
	String motivoDoDescarte(long conversaId, long numeroId, Long ultimaMsgClienteId, int aEnviar) {
		long depoisDe = ultimaMsgClienteId == null ? 0 : ultimaMsgClienteId;
		if (pedidos.existeMensagemDoAtendenteDepoisDe(conversaId, depoisDe)) {
			return "humano_assumiu";
		}
		if (pedidos.existeMensagemDoClienteDepoisDe(conversaId, depoisDe)) {
			return "cliente_mandou_mais";
		}
		String motivo = motivoDoEstado(conversaId, numeroId);
		if (motivo != null) {
			return motivo;
		}
		if (aEnviar > 0 && respostasNaHora(numeroId) + aEnviar > configs.config(numeroId).maxRespostasHora()) {
			return "limite_hora";
		}
		return null;
	}

	/**
	 * Antes do "digitando", só leitura: se o atendente ou o cliente já escreveram durante a espera do provedor (ou o estado mudou), o
	 * cliente não vê "digitando…" para nada. A conferência sob o lock continua valendo.
	 */
	boolean jaDescartada(long pedidoDbId, long conversaId, long numeroId, int aEnviar) {
		return estado.emTransacao(() -> {
			var linha = pedidos.ultimaDoPedido(pedidoDbId).orElse(null);
			return linha == null || motivoDoDescarte(conversaId, numeroId, linha.id(), aEnviar) != null;
		});
	}
}
