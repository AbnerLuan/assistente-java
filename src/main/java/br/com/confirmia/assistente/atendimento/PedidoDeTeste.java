package br.com.confirmia.assistente.atendimento;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O pedido do botão Testar integração (pedido.py:132-152 e gateway.py:468-487): sempre em sombra, sem nenhuma conversa nem dado de
 * cliente do banco. O v1 é o do síncrono; o envelope é o do gateway (v2).
 */
@Component
@NoPerfilAtendimento
public class PedidoDeTeste {

	public static final String CONVERSA_DE_TESTE = "teste-painel";
	public static final String TEXTO_DE_TESTE = "Mensagem de teste enviada pelo painel do atendimento. Não é de um cliente.";
	public static final String COLABORADOR_DE_TESTE = "5500000000001";
	public static final String REMETENTE_DE_TESTE = "5500000000000";

	private final Clock relogio;

	PedidoDeTeste(Clock relogio) {
		this.relogio = relogio;
	}

	/** {@code com_offset(db.agora())}: a hora de agora no fuso do processo, com o offset. */
	private String agora() {
		return MontagemDoPedido.comOffset(Tempo.agora(relogio), relogio.getZone());
	}

	/** {@code pedido.de_teste}: o contrato v1. */
	public Map<String, Object> deTeste(String pedidoId) {
		String agora = agora();
		var pedido = new LinkedHashMap<String, Object>();
		pedido.put("versao", MontagemDoPedido.VERSAO_CONTRATO);
		pedido.put("pedido_id", pedidoId);
		pedido.put("modo", "sombra");
		pedido.put("enviado_em", agora);
		pedido.put("conversa", mapa("id", CONVERSA_DE_TESTE, "canal", "whatsapp"));
		pedido.put("atendente", mapa("numero_id", "n-teste", "nome", "Teste do painel"));
		pedido.put("cliente", mapa("telefone", "5500000000000"));
		pedido.put("contexto", mapa("dentro_do_horario", true, "fuso", "America/Sao_Paulo"));
		pedido.put("mensagens", List.of(mapa("id", "m-teste", "autor", "cliente", "tipo", "texto", "texto", TEXTO_DE_TESTE, "enviada_em", agora)));
		pedido.put("novas_a_partir_de", "m-teste");
		return pedido;
	}

	/** {@code gateway.envelope_de_teste}: o contrato v2. */
	public Map<String, Object> envelopeDeTeste(String idPedido) {
		String agora = agora();
		var e = new LinkedHashMap<String, Object>();
		e.put("versao", EnvelopeDoGateway.VERSAO_CONTRATO);
		e.put("acao", EnvelopeDoGateway.ACAO_PEDIDO);
		e.put("idPedido", idPedido);
		e.put("modo", "sombra");
		e.put("enviadoEm", agora);
		e.put("conversaId", CONVERSA_DE_TESTE);
		e.put("numeroColaborador", COLABORADOR_DE_TESTE);
		e.put("nomeColaborador", "Teste do painel");
		e.put("numeroRemetente", REMETENTE_DE_TESTE);
		e.put("mensagem", TEXTO_DE_TESTE);
		e.put("dentroDoHorario", true);
		e.put("fuso", "America/Sao_Paulo");
		e.put("historico", List.of(mapa("id", "m-teste", "autor", "cliente", "tipo", "texto", "texto", TEXTO_DE_TESTE, "enviadaEm", agora)));
		e.put("novasAPartirDe", "m-teste");
		return e;
	}

	private static Map<String, Object> mapa(Object... paresChaveValor) {
		var m = new LinkedHashMap<String, Object>();
		for (int i = 0; i < paresChaveValor.length; i += 2) {
			m.put((String) paresChaveValor[i], paresChaveValor[i + 1]);
		}
		return m;
	}
}
