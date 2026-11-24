package br.com.confirmia.assistente.atendimento.assistente;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.simple.JdbcClient;

import br.com.confirmia.assistente.atendimento.assistente.ArgumentosDaFerramenta.ArgumentoInvalido;

/** {@code mensagens_conversa}: as últimas mensagens de uma conversa do atendimento (cliente, IA e atendente). */
final class FerramentaMensagensConversa implements FerramentaDaAssistente {

	private final Map<String, Object> propriedades = new LinkedHashMap<>();
	private final JdbcClient jdbc;
	private final MascaraDaAssistente mascara;

	FerramentaMensagensConversa(JdbcClient jdbc, MascaraDaAssistente mascara) {
		this.jdbc = jdbc;
		this.mascara = mascara;
		propriedades.put("conversa_id", Map.of("type", "integer"));
		propriedades.put("limite", FerramentaDaAssistente.inteiroComLimites(FerramentasDaAssistente.LIMITE_MENSAGENS, "Padrão 20."));
	}

	@Override
	public String nome() {
		return "mensagens_conversa";
	}

	@Override
	public String descricao() {
		return "As últimas mensagens de uma conversa do atendimento (cliente, IA e atendente).";
	}

	@Override
	public Map<String, Object> propriedades() {
		return propriedades;
	}

	@Override
	public List<String> obrigatorios() {
		return List.of("conversa_id");
	}

	@Override
	public Object executar(Map<String, Object> args) {
		Long conversaId = ArgumentosDaFerramenta.inteiro(args, "conversa_id", 1, FerramentasDaAssistente.ID_MAXIMO, null);
		if (conversaId == null) {
			throw new ArgumentoInvalido("conversa_id é obrigatório");
		}
		Long limite = ArgumentosDaFerramenta.inteiro(args, "limite", 1, FerramentasDaAssistente.LIMITE_MENSAGENS, 20L);
		var conversas = jdbc.sql("SELECT id, numero_id, jid FROM conversa WHERE id = ? AND destino_tipo = 'MODULO' AND destino_modulo = 'atendimento'")
				.param(conversaId).query().listOfRows();
		if (conversas.isEmpty()) {
			throw new ArgumentoInvalido("não existe conversa de atendimento com id " + conversaId);
		}
		var conversa = conversas.get(0);
		var linhas = new ArrayList<>(jdbc.sql("SELECT id, papel, conteudo, criado_em, pedido_id FROM mensagem WHERE conversa_id = ? ORDER BY id DESC LIMIT ?")
				.params(conversaId, limite).query().listOfRows());
		Collections.reverse(linhas);
		var autores = Map.of("user", "cliente", "assistant", "ia", "atendente", "atendente");
		var mensagens = new ArrayList<Map<String, Object>>();
		for (var m : linhas) {
			var item = new LinkedHashMap<String, Object>();
			item.put("id", m.get("id"));
			item.put("autor", autores.getOrDefault(m.get("papel"), (String) m.get("papel")));
			item.put("em", m.get("criado_em"));
			item.put("texto", mascara.cortarSeTexto(m.get("conteudo"), FerramentasDaAssistente.CORTE_TEXTO_MENSAGEM));
			item.put("pedido_id", m.get("pedido_id"));
			mensagens.add(item);
		}
		var saida = new LinkedHashMap<String, Object>();
		saida.put("conversa_id", conversaId);
		saida.put("numero_id", conversa.get("numero_id"));
		saida.put("cliente_telefone_final", ArgumentosDaFerramenta.finalDoTelefone((String) conversa.get("jid")));
		saida.put("total", linhas.size());
		saida.put("mensagens", mensagens);
		return saida;
	}

}
