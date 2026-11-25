package br.com.confirmia.assistente.base.cliente;

import java.util.Optional;
import java.util.concurrent.Callable;

import org.jspecify.annotations.Nullable;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * O cliente da operação em curso (spec F2, D3): um {@link ScopedValue} (final no Java 25), não {@code ThreadLocal}. Não vaza entre pedidos de uma
 * thread reaproveitada e não pode ser trocado no meio: ligar outro cliente dentro de um contexto já ligado, ou ligar um com uma transação do Spring
 * aberta, lança {@link IllegalStateException} (a F4 cria o caminho explícito da equipe). O contexto não passa para outra thread sozinho: cada ponto
 * que entrega trabalho a uma thread virtual ou a um executor usa {@link #propagar}. Não é estado entre pedidos (ADR-009). Só esta classe e a
 * {@link ClienteNaConexao} conhecem o valor; o resto do código não escreve {@code tenant_id}: o RLS é o mecanismo (D16).
 */
public final class ContextoDoCliente {

	/** O que está ligado: um cliente, ou {@code null} para a operação declaradamente global ({@code app.tenant_id} vazio). */
	private record Escopo(@Nullable IdDoCliente cliente) {
	}

	private static final ScopedValue<Escopo> ESCOPO = ScopedValue.newInstance();
	private static final Escopo GLOBAL = new Escopo(null);

	private ContextoDoCliente() {
	}

	/** Roda a operação no cliente. Dentro do mesmo cliente é transparente; outro cliente, ou uma transação aberta sem contexto, é erro. */
	public static <T> T executar(IdDoCliente cliente, Callable<T> operacao) {
		return rodar(new Escopo(cliente), operacao);
	}

	public static void executar(IdDoCliente cliente, Runnable operacao) {
		rodar(new Escopo(cliente), () -> {
			operacao.run();
			return null;
		});
	}

	/**
	 * Operação declaradamente global (sem cliente: {@code app.tenant_id} vazio): só serve para tabela fora do RLS; as de negócio não devolvem
	 * linha. Dentro de um contexto já ligado roda nele (não troca nada: as tabelas globais não se importam com o cliente).
	 */
	public static <T> T global(Callable<T> operacao) {
		if (ESCOPO.isBound()) {
			return chamar(operacao);
		}
		return rodar(GLOBAL, operacao);
	}

	public static Optional<IdDoCliente> atual() {
		return ESCOPO.isBound() ? Optional.ofNullable(ESCOPO.get().cliente()) : Optional.empty();
	}

	public static IdDoCliente exigir() {
		return atual().orElseThrow(SemClienteNoContexto::new);
	}

	/** O trabalho entregue a outra thread roda no contexto de quem entregou (sem contexto lá, sem contexto cá: falha fechada na conexão). */
	public static Runnable propagar(Runnable trabalho) {
		if (!ESCOPO.isBound()) {
			return trabalho;
		}
		Escopo escopo = ESCOPO.get();
		return () -> ScopedValue.where(ESCOPO, escopo).run(trabalho);
	}

	public static <T> Callable<T> propagar(Callable<T> trabalho) {
		if (!ESCOPO.isBound()) {
			return trabalho;
		}
		Escopo escopo = ESCOPO.get();
		return () -> ScopedValue.where(ESCOPO, escopo).call(trabalho::call);
	}

	/** O valor de {@code app.tenant_id} da conexão: o id, ou vazio no global. Sem contexto: {@link SemClienteNoContexto}. */
	static String valorDaConexao() {
		if (!ESCOPO.isBound()) {
			throw new SemClienteNoContexto();
		}
		IdDoCliente cliente = ESCOPO.get().cliente();
		return cliente == null ? "" : Long.toString(cliente.valor());
	}

	private static <T> T rodar(Escopo escopo, Callable<T> operacao) {
		if (ESCOPO.isBound()) {
			if (!escopo.equals(ESCOPO.get())) {
				throw new IllegalStateException("Já há um cliente no contexto: não se troca nem se aninha outro cliente");
			}
			return chamar(operacao);
		}
		if (TransactionSynchronizationManager.isActualTransactionActive()) {
			throw new IllegalStateException("Há uma transação aberta: o cliente não se liga no meio dela");
		}
		try {
			return ScopedValue.where(ESCOPO, escopo).call(operacao::call);
		}
		catch (RuntimeException | Error erro) {
			throw erro;
		}
		catch (Exception verificada) {
			throw ContextoDoCliente.<RuntimeException>relancar(verificada);
		}
	}

	private static <T> T chamar(Callable<T> operacao) {
		try {
			return operacao.call();
		}
		catch (RuntimeException | Error erro) {
			throw erro;
		}
		catch (Exception verificada) {
			throw ContextoDoCliente.<RuntimeException>relancar(verificada);
		}
	}

	/** Relança a exceção verificada como ela é (a operação do chamador continua com a mesma assinatura de erro). */
	@SuppressWarnings({"unchecked", "TypeParameterUnusedInFormals"})
	private static <E extends Throwable> E relancar(Throwable erro) throws E {
		throw (E) erro;
	}
}
