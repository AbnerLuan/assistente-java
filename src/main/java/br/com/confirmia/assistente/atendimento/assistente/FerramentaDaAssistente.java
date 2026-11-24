package br.com.confirmia.assistente.atendimento.assistente;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Uma das sete ferramentas da assistente (só leem, com limites, nunca recebem SQL nem caminho de arquivo): o nome e o esquema que o
 * modelo vê e a leitura. A permissão (D11), o envelope da saída e a captura de falha são do {@link FerramentasDaAssistente}.
 */
interface FerramentaDaAssistente {

	String nome();

	String descricao();

	/** As propriedades do esquema, na ordem em que vão ao modelo (os argumentos fora delas são recusados). */
	Map<String, Object> propriedades();

	List<String> obrigatorios();

	/** Lê os dados; {@link ArgumentosDaFerramenta.ArgumentoInvalido} vira texto de erro para o modelo. */
	Object executar(Map<String, Object> args);

	default Map<String, Object> esquema() {
		var esquema = new LinkedHashMap<String, Object>();
		esquema.put("type", "object");
		esquema.put("properties", propriedades());
		esquema.put("required", obrigatorios());
		esquema.put("additionalProperties", false);
		return esquema;
	}

	static Map<String, Object> propriedade(String tipo, String descricao) {
		var p = new LinkedHashMap<String, Object>();
		p.put("type", tipo);
		p.put("description", descricao);
		return p;
	}

	static Map<String, Object> inteiroComLimites(int maximo, String descricao) {
		var p = new LinkedHashMap<String, Object>();
		p.put("type", "integer");
		p.put("minimum", 1);
		p.put("maximum", maximo);
		p.put("description", descricao);
		return p;
	}

	/** As duas propriedades de período de {@code buscar_logs} e {@code pedidos_recentes}. */
	static Map<String, Object> propriedadesDoPeriodo() {
		var periodo = new LinkedHashMap<String, Object>();
		periodo.put("desde", propriedade("string", "Início do período (ISO, hora local do servidor). Padrão: 24 h antes de 'ate'."));
		periodo.put("ate", propriedade("string", "Fim do período (ISO). Padrão: agora. O período tem no máximo 7 dias."));
		return periodo;
	}

	/** O {@code bool(x)} do Python sobre um valor do banco. */
	static boolean verdadeiro(Object valor) {
		if (valor == null) {
			return false;
		}
		if (valor instanceof Boolean b) {
			// a borda (AdaptadorDaBorda) entrega 0/1, mas um Boolean nunca pode cair no "true" de qualquer objeto
			return b;
		}
		if (valor instanceof Number n) {
			return n.doubleValue() != 0;
		}
		if (valor instanceof String s) {
			return !s.isEmpty();
		}
		return true;
	}
}
