package br.com.confirmia.assistente.atendimento;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

/**
 * O pedido ao provedor (contrato v1, versão 1) montado do banco: a conversa, o atendente (o número do bot), o cliente, o contexto e a
 * janela de mensagens. Tipado dentro do módulo; vira o mapa do contrato só na borda ({@link #paraMapa()}, chamado por
 * {@link ProvedorDoAtendimento}), com as chaves na ordem do contrato e sem as opcionais ausentes: é esse mapa que o endpoint, o
 * gateway (cifrado) e a IA na nuvem recebem.
 */
public record PedidoAoProvedor(int versao, String pedidoId, String modo, String enviadoEm, String conversaId, Atendente atendente,
		Cliente cliente, Contexto contexto, List<Mensagem> mensagens, String novasAPartirDe) {

	/** O número do bot: {@code nome} e {@code telefone} só vão se o número os tem. */
	public record Atendente(String numeroId, @Nullable String nome, @Nullable String telefone) {
	}

	/** O cliente: {@code nomeWhatsapp} só vai se há um nome. */
	public record Cliente(String telefone, @Nullable String nomeWhatsapp) {
	}

	public record Contexto(boolean dentroDoHorario, @Nullable String fuso) {
	}

	public record Mensagem(String id, @Nullable String autor, String tipo, String texto, String enviadaEm) {
	}

	/** O mapa do contrato, com as chaves na ordem de sempre (o corpo enviado à empresa sai nessa ordem). */
	public Map<String, Object> paraMapa() {
		var itens = new ArrayList<Map<String, Object>>();
		for (Mensagem m : mensagens) {
			var item = new LinkedHashMap<String, Object>();
			item.put("id", m.id());
			item.put("autor", m.autor());
			item.put("tipo", m.tipo());
			item.put("texto", m.texto());
			item.put("enviada_em", m.enviadaEm());
			itens.add(item);
		}
		var doAtendente = new LinkedHashMap<String, Object>();
		doAtendente.put("numero_id", atendente.numeroId());
		if (atendente.nome() != null) {
			doAtendente.put("nome", atendente.nome());
		}
		if (atendente.telefone() != null) {
			doAtendente.put("telefone", atendente.telefone());
		}
		var doCliente = new LinkedHashMap<String, Object>();
		doCliente.put("telefone", cliente.telefone());
		if (cliente.nomeWhatsapp() != null) {
			doCliente.put("nome_whatsapp", cliente.nomeWhatsapp());
		}
		var doContexto = new LinkedHashMap<String, Object>();
		doContexto.put("dentro_do_horario", contexto.dentroDoHorario());
		doContexto.put("fuso", contexto.fuso());
		var pedido = new LinkedHashMap<String, Object>();
		pedido.put("versao", versao);
		pedido.put("pedido_id", pedidoId);
		pedido.put("modo", modo);
		pedido.put("enviado_em", enviadoEm);
		var daConversa = new LinkedHashMap<String, Object>();
		daConversa.put("id", conversaId);
		daConversa.put("canal", "whatsapp");
		pedido.put("conversa", daConversa);
		pedido.put("atendente", doAtendente);
		pedido.put("cliente", doCliente);
		pedido.put("contexto", doContexto);
		pedido.put("mensagens", itens);
		pedido.put("novas_a_partir_de", novasAPartirDe);
		return pedido;
	}
}
