package br.com.confirmia.assistente.base.limites;

import org.springframework.jdbc.core.simple.JdbcClient;
import java.util.function.Supplier;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.base.cliente.ClienteDaInstalacao;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.equipe.FuncoesExtras;
import br.com.confirmia.assistente.base.equipe.FuncoesLiberadas;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.termos.RegistroDeAceites;

/**
 * O número de um cliente que não é o da instalação (spec C, C1, D14): o nome da instância precisa começar por {@code atend-c<id do cliente>-} ({@code 422}, sem
 * tocar a Evolution: um cliente não cadastra uma instância órfã que não é dele nem descobre pelo {@code 409} que um nome existe), o cliente não passa do limite da
 * função "Números de WhatsApp" (spec O, O7: o que a equipe libera em Acessos do cliente, padrão 1; conta os números ativos dele; {@code 403 limite_de_numeros})
 * e o termo de risco da conexão vigente precisa estar aceito ({@code 409 aceite_pendente}; aceito uma vez por cliente, vale para os números novos). O cliente da instalação
 * (a operação de hoje) passa por tudo sem mudança. Quem chama é o cadastro de número, antes de qualquer chamada à Evolution.
 */
@Component
public class PortaoDoNumeroNovo {

	public static final String TERMO_DE_RISCO = "termo-de-risco-da-conexao";
	private static final java.util.regex.Pattern PREFIXO_DE_CLIENTE = java.util.regex.Pattern.compile("^atend-c[0-9]+-");

	private final ClienteDaInstalacao instalacao;
	private final FuncoesLiberadas funcoes;
	private final RegistroDeAceites aceites;
	private final JdbcClient jdbc;
	private final TransactionTemplate transacao;

	PortaoDoNumeroNovo(ClienteDaInstalacao instalacao, FuncoesLiberadas funcoes, RegistroDeAceites aceites, JdbcClient jdbc, TransactionTemplate transacao) {
		this.transacao = transacao;
		this.instalacao = instalacao;
		this.funcoes = funcoes;
		this.aceites = aceites;
		this.jdbc = jdbc;
	}

	/** O prefixo das instâncias do cliente do contexto, ou vazio se ele é o da instalação (sem regra de prefixo). */
	public String prefixoDoCliente() {
		var cliente = ContextoDoCliente.exigir();
		return cliente.equals(instalacao.id()) ? "" : "atend-c" + cliente.valor() + "-";
	}

	public void conferir(String instancia) {
		var cliente = ContextoDoCliente.exigir();
		if (cliente.equals(instalacao.id())) {
			// O cliente da instalação não cria instância no espaço de nome dos outros clientes (atend-c<dígitos>-)
			if (PREFIXO_DE_CLIENTE.matcher(instancia).find()) {
				throw new ErroHttp(422, "O identificador 'atend-c<número>-' é reservado aos clientes");
			}
			return;
		}
		String prefixo = prefixoDoCliente();
		if (!instancia.startsWith(prefixo)) {
			throw new ErroHttp(422, "O identificador da conexão começa por '" + prefixo + "'");
		}
		conferirLimite();
		conferirAceite();
	}

	/**
	 * A reativação de um número (PATCH {@code ativo: true}) também exige o termo de risco vigente aceito ({@code 409 aceite_pendente}), para o cliente que não é o
	 * da instalação: senão o cliente sem aceite voltaria a usar uma conexão desligada.
	 */
	public void conferirAceiteDaReativacao() {
		if (!ContextoDoCliente.exigir().equals(instalacao.id())) {
			conferirAceite();
		}
	}

	private void conferirAceite() {
		if (!aceites.emDia(TERMO_DE_RISCO)) {
			throw new ErroHttp(409, "aceite_pendente");
		}
	}

	/**
	 * Grava o número sob o limite, na MESMA transação que confere o limite e sob um lock por cliente ({@code pg_advisory_xact_lock}): dois cadastros simultâneos do
	 * mesmo cliente não passam juntos do limite (o que {@link #conferir} lê antes é só uma recusa rápida, antes de tocar a Evolution). Quem chama liga o
	 * {@code insercao} ao mesmo {@code JdbcClient}; se ela falhar (ou o teto estourar) nada fica gravado, e quem chamou desfaz o que já fez fora do banco (a instância
	 * criada na Evolution). O cliente da instalação não tem regra: a inserção roda direto.
	 */
	public <T> T inserirSobOTeto(Supplier<T> insercao) {
		var cliente = ContextoDoCliente.exigir();
		if (cliente.equals(instalacao.id())) {
			return insercao.get();
		}
		return transacao.execute(status -> {
			tomarOLock(cliente.valor());
			conferirLimite();
			return insercao.get();
		});
	}

	/**
	 * Roda a seção que tira um número do cliente (spec P1: desistir de um número que nunca conectou) sob o mesmo lock por cliente da criação: a saída de um número e a contagem do
	 * limite nunca se misturam. Não confere o limite (sair só abre vaga).
	 */
	public <T> T sobOLockDosNumeros(Supplier<T> secao) {
		var cliente = ContextoDoCliente.exigir();
		return transacao.execute(status -> {
			tomarOLock(cliente.valor());
			return secao.get();
		});
	}

	private void tomarOLock(long cliente) {
		jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended('numero-novo:' || ?::text, 0))").param(cliente).query(Object.class).optional();
	}

	/** O limite da função "Números de WhatsApp" do cliente (O7): os números ativos dele; desativar um libera a vaga, reativar a ocupa de novo. */
	private void conferirLimite() {
		int limite = funcoes.limite(FuncoesExtras.NUMEROS_DE_WHATSAPP);
		if (jdbc.sql("SELECT count(*) FROM numero WHERE ativo").query(Long.class).single() >= limite) {
			throw new ErroHttp(403, "limite_de_numeros");
		}
	}
}
