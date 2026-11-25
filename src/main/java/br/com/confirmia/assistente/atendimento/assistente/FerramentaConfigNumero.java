package br.com.confirmia.assistente.atendimento.assistente;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.simple.JdbcClient;

import br.com.confirmia.assistente.base.cliente.LinhaSemCliente;
import br.com.confirmia.assistente.atendimento.assistente.ArgumentosDaFerramenta.ArgumentoInvalido;
import br.com.confirmia.assistente.base.json.JsonDoPythonLido;

/** {@code config_numero}: a configuração de atendimento de um número, sem segredos (leitura pura: não cria a linha que falta). */
final class FerramentaConfigNumero implements FerramentaDaAssistente {

	private final Map<String, Object> propriedades = new LinkedHashMap<>(Map.of("numero_id", Map.of("type", "integer")));
	private final JdbcClient jdbc;
	private final MascaraDaAssistente mascara;

	FerramentaConfigNumero(JdbcClient jdbc, MascaraDaAssistente mascara) {
		this.jdbc = jdbc;
		this.mascara = mascara;
	}

	@Override
	public String nome() {
		return "config_numero";
	}

	@Override
	public String descricao() {
		return "A configuração de atendimento de um número (modo, horário, limites, instruções da IA). "
				+ "Sem segredos.";
	}

	@Override
	public Map<String, Object> propriedades() {
		return propriedades;
	}

	@Override
	public List<String> obrigatorios() {
		return List.of("numero_id");
	}

	@Override
	public Object executar(Map<String, Object> args) {
		Long numeroId = ArgumentosDaFerramenta.inteiro(args, "numero_id", 1, FerramentasDaAssistente.ID_MAXIMO, null);
		if (numeroId == null) {
			throw new ArgumentoInvalido("numero_id é obrigatório");
		}
		var numero = jdbc.sql("SELECT id, apelido, telefone, status, ativo FROM numero WHERE id = ?").param(numeroId).query().listOfRows();
		if (numero.isEmpty()) {
			throw new ArgumentoInvalido("não existe número com id " + numeroId);
		}
		// Leitura pura: criar a linha de configuração que falta seria escrita
		var cfgs = jdbc.sql("SELECT * FROM atendimento_config WHERE numero_id = ?").param(numeroId).query(LinhaSemCliente::comoListOfRows).list();
		Map<String, Object> cfg = cfgs.isEmpty() ? null : cfgs.get(0);
		var n = numero.get(0);
		var saida = new LinkedHashMap<String, Object>();
		saida.put("numero_id", numeroId);
		saida.put("apelido", n.get("apelido"));
		saida.put("telefone_final", ArgumentosDaFerramenta.finalDoTelefone((String) n.get("telefone")));
		saida.put("estado_conexao", n.get("status"));
		saida.put("ativo", FerramentaDaAssistente.verdadeiro(n.get("ativo")));
		saida.put("configuracao_gravada", cfg != null);
		if (cfg != null) {
			cfg.forEach((campo, valor) -> {
				if (!List.of("numero_id", "comandos_autorizados_json", "grupo_interno_jid").contains(campo)) {
					saida.put(campo, mascara.cortarSeTexto(valor, FerramentasDaAssistente.CORTE_CONFIG));
				}
			});
			saida.put("grupo_interno_configurado", FerramentaDaAssistente.verdadeiro(cfg.get("grupo_interno_jid")));
			saida.put("comandos_autorizados_quantidade", quantidadeDeComandos(cfg.get("comandos_autorizados_json")));
		}
		return saida;
	}

	/** O {@code len(json.loads(x or "[]"))}: JSON inválido é nulo (o {@code ValueError}); número ou nulo é o {@code TypeError}. */
	private static Object quantidadeDeComandos(Object json) {
		String texto = json == null || "".equals(json) ? "[]" : json.toString();
		Object lido;
		try {
			lido = JsonDoPythonLido.ler(texto);
		}
		catch (JsonDoPythonLido.JsonInvalido invalido) {
			return null;
		}
		if (lido instanceof List<?> lista) {
			return lista.size();
		}
		if (lido instanceof Map<?, ?> mapa) {
			return mapa.size();
		}
		if (lido instanceof String s) {
			return s.codePointCount(0, s.length());
		}
		throw new IllegalStateException("tipo sem len()");
	}

}
