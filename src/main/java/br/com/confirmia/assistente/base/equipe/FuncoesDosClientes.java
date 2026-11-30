package br.com.confirmia.assistente.base.equipe;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.equipe.FuncoesExtras.Funcao;
import br.com.confirmia.assistente.base.erro.ErroHttp;

/**
 * Os acessos do cliente (spec O, O5): a equipe liga e desliga as funções extras de um cliente e ajusta o limite das de limite, sempre com motivo. Só na camada da equipe
 * ({@code equipe.funcao_do_cliente}, só inclusão): cada mudança é uma linha com quem, quando e por quê, e o estado de hoje é a última. O catálogo das funções mora no código
 * ({@link FuncoesExtras}); quem nunca teve linha está no padrão (desligada).
 */
@Component
public class FuncoesDosClientes {

	public static final int MOTIVO_MINIMO = 3;
	public static final int MOTIVO_MAXIMO = 500;
	private static final int HISTORICO = 50;
	// Os instantes saem como milissegundos desde a época: a borda do banco devolve data como texto no fuso da instalação, e aqui o fuso não pode importar
	private static final String EM = "(extract(epoch from f.feito_em) * 1000)::bigint AS em_ms";

	private final JdbcClient jdbc;
	private final Clock relogio;
	private final TransactionTemplate transacao;

	FuncoesDosClientes(JdbcClient jdbc, Clock relogio, TransactionTemplate transacao) {
		this.jdbc = jdbc;
		this.relogio = relogio;
		this.transacao = transacao;
	}

	/** O estado de hoje de cada função do catálogo para o cliente, com o último registro (quem, quando, por quê); 404 se o cliente não existe. */
	public List<Map<String, Object>> listar(long clienteId) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> {
			exigirCliente(clienteId);
			var ultimas = new LinkedHashMap<String, Map<String, Object>>();
			jdbc.sql("SELECT DISTINCT ON (f.funcao) f.funcao, f.ligada, f.limite, f.motivo, " + EM + ", m.nome AS por FROM equipe.funcao_do_cliente f "
					+ "LEFT JOIN equipe.membro m ON m.id = f.feito_por WHERE f.cliente_id = ? ORDER BY f.funcao, f.id DESC").param(clienteId)
					.query((rs, i) -> {
						var linha = new LinkedHashMap<String, Object>();
						linha.put("ligada", rs.getBoolean("ligada"));
						int limite = rs.getInt("limite");
						linha.put("limite", rs.wasNull() ? null : limite);
						linha.put("motivo", rs.getString("motivo"));
						linha.put("por", rs.getString("por"));
						linha.put("em", Instant.ofEpochMilli(rs.getLong("em_ms")).toString());
						ultimas.put(rs.getString("funcao"), linha);
						return null;
					}).list();
			var saida = new ArrayList<Map<String, Object>>();
			for (Funcao f : FuncoesExtras.CATALOGO) {
				var item = new LinkedHashMap<String, Object>();
				var padrao = FuncoesLiberadas.padrao(f);
				var ultima = ultimas.get(f.chave());
				item.put("funcao", f.chave());
				item.put("rotulo", f.rotulo());
				item.put("descricao", f.descricao());
				item.put("tipo", f.tipo().valor());
				item.put("ligada", ultima == null ? padrao.ligada() : ultima.get("ligada"));
				item.put("limite", ultima == null ? padrao.limite() : ultima.get("limite"));
				item.put("padrao", f.padrao());
				item.put("maximo", f.tipo() == FuncoesExtras.Tipo.LIMITE ? f.maximo() : null);
				item.put("motivo", ultima == null ? null : ultima.get("motivo"));
				item.put("por", ultima == null ? null : ultima.get("por"));
				item.put("em", ultima == null ? null : ultima.get("em"));
				saida.add(item);
			}
			return saida;
		});
	}

	/** O histórico do cliente (as últimas mudanças, da mais nova para a mais antiga). */
	public List<Map<String, Object>> historico(long clienteId) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> {
			exigirCliente(clienteId);
			return jdbc.sql("SELECT f.funcao, f.ligada, f.limite, f.motivo, " + EM + ", m.nome AS por FROM equipe.funcao_do_cliente f "
					+ "LEFT JOIN equipe.membro m ON m.id = f.feito_por WHERE f.cliente_id = ? ORDER BY f.id DESC LIMIT ?").params(clienteId, HISTORICO)
					.query((rs, i) -> {
						var linha = new LinkedHashMap<String, Object>();
						String chave = rs.getString("funcao");
						linha.put("funcao", chave);
						linha.put("rotulo", FuncoesExtras.achar(chave).map(Funcao::rotulo).orElse(chave));
						linha.put("ligada", rs.getBoolean("ligada"));
						int limite = rs.getInt("limite");
						linha.put("limite", rs.wasNull() ? null : limite);
						linha.put("motivo", rs.getString("motivo"));
						linha.put("por", rs.getString("por"));
						linha.put("em", Instant.ofEpochMilli(rs.getLong("em_ms")).toString());
						return (Map<String, Object>) linha;
					}).list();
		});
	}

	/**
	 * Liga ou desliga uma função de liga ({@code ligada}) ou ajusta o limite de uma de limite ({@code limite}), com motivo (3 a 500 caracteres, já sem espaços nas pontas).
	 * 404 se o cliente ou a função não existem; 409 {@code sem_mudanca} se o pedido repete o estado de hoje (o histórico não ganha linha vazia).
	 */
	public Map<String, Object> mudar(long clienteId, String chave, @Nullable Boolean ligada, @Nullable Integer limite, String motivo, long membroId) {
		Funcao funcao = FuncoesExtras.achar(chave).orElseThrow(() -> new ErroHttp(404, "Função não encontrada"));
		// Um lock por (cliente, função) e a conferência do estado de hoje na MESMA transação que grava: dois PUT simultâneos nunca gravam duas linhas iguais
		return ContextoDoCliente.naCamadaDaEquipe(() -> transacao.execute(status -> {
			jdbc.sql("SELECT pg_advisory_xact_lock(hashtext(?))").param("funcao_do_cliente:" + clienteId + ":" + chave).query().singleRow();
			exigirCliente(clienteId);
			boolean doTipoLimite = funcao.tipo() == FuncoesExtras.Tipo.LIMITE;
			boolean novaLigada = doTipoLimite || Boolean.TRUE.equals(ligada);
			Integer novoLimite = doTipoLimite ? limite : null;
			var atual = listar(clienteId).stream().filter(i -> chave.equals(i.get("funcao"))).findFirst().orElseThrow();
			if (Boolean.valueOf(novaLigada).equals(atual.get("ligada")) && java.util.Objects.equals(novoLimite, atual.get("limite"))) {
				throw new ErroHttp(409, "sem_mudanca");
			}
			jdbc.sql("INSERT INTO equipe.funcao_do_cliente (cliente_id, funcao, ligada, limite, motivo, feito_por, feito_em) VALUES (?, ?, ?, ?, ?, ?, ?)")
					.params(clienteId, chave, novaLigada, novoLimite, motivo, membroId, OffsetDateTime.now(relogio)).update();
			return listar(clienteId).stream().filter(i -> chave.equals(i.get("funcao"))).findFirst().orElseThrow();
		}));
	}

	private void exigirCliente(long clienteId) {
		boolean existe = jdbc.sql("SELECT EXISTS (SELECT 1 FROM equipe.clientes() WHERE id = ?)").param(clienteId).query(Boolean.class).single();
		if (!existe) {
			throw new ErroHttp(404, "Cliente não encontrado");
		}
	}
}
