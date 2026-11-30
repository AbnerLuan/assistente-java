package br.com.confirmia.assistente.base.equipe;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.equipe.FuncoesExtras.Funcao;

/**
 * O que a equipe liberou para o cliente do contexto (spec O, O5): lido de {@code equipe.funcoes_do_cliente_atual()}, a função SECURITY DEFINER só de leitura que devolve o
 * estado de hoje das funções do PRÓPRIO cliente (a camada da equipe não se abre dentro de uma sessão de cliente). Sem linha, vale o padrão do catálogo: desligada, e o
 * limite inicial nas de limite. Lido a cada pedido, como as permissões: liberar ou tirar vale já no pedido seguinte.
 */
@Component
public class FuncoesLiberadas {

	/** O estado de uma função para o cliente: ligada (nas de limite, sempre) e o limite (nulo nas de liga). */
	public record Estado(boolean ligada, @Nullable Integer limite) {
	}

	private final JdbcClient jdbc;

	FuncoesLiberadas(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** O estado de todas as funções do catálogo para o cliente do contexto (o padrão onde a equipe nunca mexeu). */
	public Map<String, Estado> doClienteAtual() {
		var gravado = new LinkedHashMap<String, Estado>();
		jdbc.sql("SELECT r_funcao, r_ligada, r_limite FROM equipe.funcoes_do_cliente_atual()")
				.query((rs, i) -> {
					int limite = rs.getInt("r_limite");
					gravado.put(rs.getString("r_funcao"), new Estado(rs.getBoolean("r_ligada"), rs.wasNull() ? null : limite));
					return null;
				}).list();
		var estados = new LinkedHashMap<String, Estado>();
		for (Funcao f : FuncoesExtras.CATALOGO) {
			estados.put(f.chave(), gravado.getOrDefault(f.chave(), padrao(f)));
		}
		return estados;
	}

	/** O estado de quando a equipe nunca mexeu na função. */
	public static Estado padrao(Funcao f) {
		return f.tipo() == FuncoesExtras.Tipo.LIMITE ? new Estado(true, f.padrao()) : new Estado(false, null);
	}

	/** A função de liga está ligada para o cliente do contexto? */
	public boolean ligada(String chave) {
		var estado = doClienteAtual().get(chave);
		return estado != null && estado.ligada();
	}

	/** O limite de uma função de limite para o cliente do contexto (o padrão do catálogo se a equipe nunca ajustou). */
	public int limite(String chave) {
		var estado = doClienteAtual().get(chave);
		var funcao = FuncoesExtras.achar(chave).orElseThrow();
		return estado == null || estado.limite() == null ? funcao.padrao() : estado.limite();
	}

	/** As funções técnicas do painel destravadas pelas extras ligadas para o cliente do contexto. */
	public Set<String> permissoesLiberadas() {
		var liberadas = new LinkedHashSet<String>();
		var estados = doClienteAtual();
		for (Funcao f : FuncoesExtras.CATALOGO) {
			var estado = estados.get(f.chave());
			if (f.permissao() != null && estado != null && estado.ligada()) {
				liberadas.add(f.permissao());
			}
		}
		return liberadas;
	}
}
