package br.com.confirmia.assistente.atendimento.assistente;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.simple.JdbcClient;

import br.com.confirmia.assistente.atendimento.assistente.ArgumentosDaFerramenta.ArgumentoInvalido;
import br.com.confirmia.assistente.atendimento.assistente.ArgumentosDaFerramenta.Periodo;

/** {@code pedidos_recentes}: pedidos ao provedor de IA ou gateway, sem o JSON das mensagens e com a mensagem do cliente cortada. */
final class FerramentaPedidosRecentes implements FerramentaDaAssistente {

	private final Map<String, Object> propriedades = new LinkedHashMap<>(FerramentaDaAssistente.propriedadesDoPeriodo());
	private final JdbcClient jdbc;
	private final Clock relogio;
	private final MascaraDaAssistente mascara;

	FerramentaPedidosRecentes(JdbcClient jdbc, Clock relogio, MascaraDaAssistente mascara) {
		this.jdbc = jdbc;
		this.relogio = relogio;
		this.mascara = mascara;
		propriedades.put("numero_id", FerramentaDaAssistente.propriedade("integer", "Só deste número."));
		propriedades.put("conversa_id", FerramentaDaAssistente.propriedade("integer", "Só desta conversa."));
		propriedades.put("so_erros", FerramentaDaAssistente.propriedade("boolean", "Só os pedidos com erro."));
		propriedades.put("limite", FerramentaDaAssistente.inteiroComLimites(FerramentasDaAssistente.LIMITE_PEDIDOS, "Padrão 20."));
	}

	@Override
	public String nome() {
		return "pedidos_recentes";
	}

	@Override
	public String descricao() {
		return "Pedidos ao provedor de IA ou gateway: horário, modo, status HTTP, duração, ação, erro, "
				+ "status do gateway e a mensagem do cliente (cortada).";
	}

	@Override
	public Map<String, Object> propriedades() {
		return propriedades;
	}

	@Override
	public List<String> obrigatorios() {
		return List.of();
	}

	@Override
	public Object executar(Map<String, Object> args) {
		Periodo p = ArgumentosDaFerramenta.periodo(args, relogio);
		Long limite = ArgumentosDaFerramenta.inteiro(args, "limite", 1, FerramentasDaAssistente.LIMITE_PEDIDOS, 20L);
		// limite nulo (a chave presente com null): no SQLite o LIMIT NULL dava erro de tipo e a ferramenta devolvia o erro genérico; no PostgreSQL seria
		// sem limite. O erro genérico fica, para a ferramenta nunca devolver o banco inteiro.
		if (limite == null) {
			throw new IllegalStateException("limite nulo");
		}
		Long numeroId = ArgumentosDaFerramenta.inteiro(args, "numero_id", 1, FerramentasDaAssistente.ID_MAXIMO, null);
		Long conversaId = ArgumentosDaFerramenta.inteiro(args, "conversa_id", 1, FerramentasDaAssistente.ID_MAXIMO, null);
		Object soErros = args.containsKey("so_erros") ? args.get("so_erros") : Boolean.FALSE;
		if (!(soErros instanceof Boolean erros)) {
			throw new ArgumentoInvalido("so_erros precisa ser verdadeiro ou falso");
		}
		// iniciado_em é gravado com segundos
		String desde = p.desde().substring(0, 19);
		String ate = p.ate().substring(0, 19);
		var filtros = new ArrayList<String>(List.of("p.iniciado_em >= ?", "p.iniciado_em <= ?"));
		var params = new ArrayList<Object>(List.of(desde, ate));
		if (numeroId != null) {
			filtros.add("c.numero_id = ?");
			params.add(numeroId);
		}
		if (conversaId != null) {
			filtros.add("p.conversa_id = ?");
			params.add(conversaId);
		}
		if (erros) {
			filtros.add("coalesce(p.erro, '') != ''");
		}
		params.add(limite);
		// Nunca mensagens_json: o texto do cliente vem da mensagem que gerou o pedido, cortado
		var linhas = jdbc.sql("SELECT p.pedido_id, p.conversa_id, c.numero_id, p.modo, p.provedor, p.transporte, p.iniciado_em, p.concluido_em, "
				+ "p.http_status, p.duracao_ms, p.acao, p.erro, p.gateway_status, p.motivo, m.conteudo AS mensagem_cliente "
				+ "FROM atendimento_pedido p JOIN conversa c ON c.id = p.conversa_id "
				+ "LEFT JOIN mensagem m ON m.id = p.ultima_msg_cliente_id WHERE " + String.join(" AND ", filtros)
				+ " ORDER BY p.id DESC LIMIT ?").params(params).query().listOfRows();
		var pedidos = new ArrayList<Map<String, Object>>();
		for (var linha : linhas) {
			var pedido = new LinkedHashMap<String, Object>();
			linha.forEach((k, v) -> {
				if (!"mensagem_cliente".equals(k) && !"motivo".equals(k)) {
					pedido.put(k, v);
				}
			});
			pedido.put("motivo", mascara.cortarSeTexto(linha.get("motivo"), FerramentasDaAssistente.CORTE_MOTIVO));
			pedido.put("mensagem_cliente", mascara.cortarSeTexto(linha.get("mensagem_cliente"), FerramentasDaAssistente.CORTE_MENSAGEM_CLIENTE));
			pedidos.add(pedido);
		}
		var saida = new LinkedHashMap<String, Object>();
		var periodo = new LinkedHashMap<String, Object>();
		periodo.put("desde", desde);
		periodo.put("ate", ate);
		saida.put("periodo", periodo);
		saida.put("total", linhas.size());
		saida.put("pedidos", pedidos);
		return saida;
	}

}
