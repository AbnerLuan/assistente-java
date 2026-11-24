package br.com.confirmia.assistente.numeros.banco;

import java.util.LinkedHashMap;
import java.util.Map;

import br.com.confirmia.assistente.numeros.conexao.EstadoDasConexoes;

/** numero_saida do rotas.py, na ordem das chaves do Python. Sem bot_lid. */
public final class SaidaDoNumero {

	private SaidaDoNumero() {
	}

	/** A situação da conexão (numeros.situacao): motivo, proxima_tentativa e aviso, que ficam null em repouso. */
	public static Map<String, Object> saida(Numero n, EstadoDasConexoes.Situacao situacao) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("id", n.id());
		m.put("instancia", n.instancia());
		m.put("apelido", n.apelido());
		m.put("telefone", n.telefone());
		m.put("status", n.status());
		m.put("status_em", n.statusEm());
		m.put("principal", n.principal());
		m.put("ativo", n.ativo());
		if (n.destinoTipo() == null) {
			m.put("destino_padrao", null);
		}
		else {
			Map<String, Object> d = new LinkedHashMap<>();
			d.put("tipo", n.destinoTipo());
			d.put("id", n.destinoId());
			d.put("modulo", n.destinoModulo());
			m.put("destino_padrao", d);
		}
		m.put("conversas", n.conversas());
		m.put("motivo", situacao.motivo());
		m.put("proxima_tentativa", situacao.proximaTentativa());
		m.put("aviso", situacao.aviso());
		return m;
	}
}
