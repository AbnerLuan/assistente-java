package br.com.confirmia.assistente.atendimento;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.infra.RepositorioDePedidos;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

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
	private final NumerosDoAgendador numeros;
	private final ReservasDaHora reservas;
	private final ContatosIgnorados ignorados;

	ConferenciaDoEnvio(RepositorioDePedidos pedidos, EstadoDaConversa estado, ConfigDoAtendimento configs, Modos modos,
			NumerosDoAgendador numeros, ReservasDaHora reservas, ContatosIgnorados ignorados) {
		this.pedidos = pedidos;
		this.estado = estado;
		this.configs = configs;
		this.modos = modos;
		this.numeros = numeros;
		this.reservas = reservas;
		this.ignorados = ignorados;
	}

	/** As mensagens da IA da última hora já gravadas e as reservadas por envios em curso. */
	int respostasNaHora(long numeroId) {
		return estado.respostasNaUltimaHora(numeroId) + reservas.reservadas(numeroId);
	}

	/** {@link #respostasNaHora} de todos os números numa consulta só (os sem resposta nem reserva ficam de fora). */
	java.util.Map<Long, Integer> respostasNaHoraPorNumero(java.util.Collection<Long> numeros) {
		var saida = new java.util.HashMap<>(estado.respostasNaUltimaHoraPorNumero());
		for (Long id : numeros) {
			int reservadas = reservas.reservadas(id);
			if (reservadas > 0) {
				saida.merge(id, reservadas, Integer::sum);
			}
		}
		return saida;
	}

	/**
	 * Conferido sob o lock antes de cada mensagem: o painel, o comando e o bloqueio mudam o estado e o modo sem o lock da conversa,
	 * então uma mudança feita enquanto uma mensagem saía vale a partir da seguinte.
	 */
	@Nullable
	String motivoDoEstado(long conversaId, long numeroId) {
		EstadoDaConversa.LinhaDeEstado atual = estado.linha(conversaId);
		if (atual == null || !"ia".equals(atual.estado())) {
			return "estado_mudou";
		}
		// Spec G (G3): o contato entrou na lista "a IA não responde" enquanto a resposta era preparada
		if (ignorados.ignoradaDaConversa(conversaId)) {
			return "ia_desligada";
		}
		if (!modos.real(configs.config(numeroId).modo())) {
			return "modo_mudou";
		}
		if (numeros.parado(numeroId)) {
			return "numero_inativo";
		}
		return null;
	}

	/**
	 * Passo 7, sob o lock: o que mudou desde o pedido, pelos ids de mensagem (o agora tem resolução de segundos e não desempata). null =
	 * pode enviar. A mensagem do atendente também muda o estado: por isso é conferida antes. Com {@code aEnviar} > 0 (responder), o
	 * limite por hora é conferido de novo com as mensagens do pedido.
	 */
	@Nullable
	String motivoDoDescarte(long conversaId, long numeroId, @Nullable Long ultimaMsgClienteId, int aEnviar) {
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
