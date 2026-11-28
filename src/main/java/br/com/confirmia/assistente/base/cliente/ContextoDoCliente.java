package br.com.confirmia.assistente.base.cliente;

import java.util.Optional;
import java.util.concurrent.Callable;

import org.jspecify.annotations.Nullable;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * O cliente da operação em curso (spec F2, D3): um {@link ScopedValue} (final no Java 25), não {@code ThreadLocal}. Não vaza entre pedidos de uma
 * thread reaproveitada e não pode ser trocado no meio: ligar outro cliente dentro de um contexto já ligado, ou ligar um com uma transação do Spring
 * aberta, lança {@link IllegalStateException}. O único aninhamento permitido é o caminho explícito da equipe Deu Retorno (spec F4, D3): {@link #naCamadaDaEquipe}
 * abre a camada da equipe (sem cliente) e, de dentro dela, {@link #entrarNoCliente} entra num cliente. O contexto não passa para outra thread sozinho: cada ponto
 * que entrega trabalho a uma thread virtual ou a um executor usa {@link #propagar}. Não é estado entre pedidos (ADR-009). Só esta classe e a
 * {@link ClienteNaConexao} conhecem o valor; o resto do código não escreve {@code tenant_id}: o RLS é o mecanismo (D16).
 */
public final class ContextoDoCliente {

	/**
	 * O que está ligado: um cliente, ou {@code null} para a operação declaradamente global ({@code app.tenant_id} vazio). {@code doPedido}: ligado
	 * pelo filtro a partir do token, antes de a rota ser conhecida; uma rota sem sessão (login, webhook, retorno do gateway) resolve o próprio
	 * cliente por fonte confiável e pode trocá-lo ({@link #naRota}).
	 */
	private record Escopo(@Nullable IdDoCliente cliente, boolean doPedido, boolean camada, @Nullable SessaoDaEquipe equipe, boolean suspenso) {

		Escopo(@Nullable IdDoCliente cliente) {
			this(cliente, false, false, null, false);
		}

		Escopo(@Nullable IdDoCliente cliente, boolean doPedido) {
			this(cliente, doPedido, false, null, false);
		}

		Escopo(@Nullable IdDoCliente cliente, boolean doPedido, boolean camada, @Nullable SessaoDaEquipe equipe) {
			this(cliente, doPedido, camada, equipe, false);
		}

		boolean mesmoCliente(Escopo outro) {
			return java.util.Objects.equals(cliente, outro.cliente);
		}
	}

	/** O que a conexão leva: o valor de {@code app.tenant_id} e o de {@code app.camada} (spec F4, D3); as três formas: cliente, camada da equipe e global. */
	record Chaves(String tenant, String camada) {
	}

	private static final ScopedValue<Escopo> ESCOPO = ScopedValue.newInstance();
	private static final Escopo GLOBAL = new Escopo(null);

	private ContextoDoCliente() {
	}

	/** Roda a operação no cliente. Dentro do mesmo cliente é transparente; outro cliente, ou uma transação aberta sem contexto, é erro. */
	public static <T> T executar(IdDoCliente cliente, Callable<T> operacao) {
		return rodar(new Escopo(cliente), operacao);
	}

	/**
	 * O cliente que o filtro tirou do token do pedido (F2b, D10): vale até a rota decidir outra coisa. Igual a {@link #executar} se já houver
	 * cliente ligado.
	 */
	public static <T> T doPedido(IdDoCliente cliente, Callable<T> operacao) {
		return rodar(new Escopo(cliente, true), operacao);
	}

	/**
	 * Para a rota que não tem sessão do painel e descobre o próprio cliente por fonte confiável (login, instância da Evolution, chave do
	 * gateway): liga o cliente resolvido. Se o filtro já ligou um cliente do token do pedido (um {@code Authorization} que a rota nem usa),
	 * ele é trocado por este; um cliente ligado por {@link #executar} (de quem chamou, de propósito) continua sem troca.
	 */
	public static <T> T naRota(IdDoCliente cliente, Callable<T> operacao) {
		return naRota(cliente, false, operacao);
	}

	/**
	 * Como {@link #naRota(IdDoCliente, Callable)}, sabendo que o cliente está {@code suspenso} (spec F4, D14): o webhook dele grava a mensagem e não responde. A marca
	 * viaja com o contexto ({@link #propagar}) até o processamento do evento, que a lê em {@link #suspenso()}; fora do webhook nada a liga.
	 */
	public static <T> T naRota(IdDoCliente cliente, boolean suspenso, Callable<T> operacao) {
		Escopo novo = new Escopo(cliente, false, false, null, suspenso);
		// Um Authorization do mesmo cliente que o webhook nem usa não pode apagar a marca de suspenso: troca também quando só ela difere
		if (ESCOPO.isBound() && ESCOPO.get().doPedido() && (!ESCOPO.get().mesmoCliente(novo) || ESCOPO.get().suspenso() != suspenso)) {
			try {
				return ScopedValue.where(ESCOPO, novo).call(operacao::call);
			}
			catch (RuntimeException | Error erro) {
				throw erro;
			}
			catch (Exception verificada) {
				throw ContextoDoCliente.<RuntimeException>relancar(verificada);
			}
		}
		return rodar(novo, operacao);
	}

	/**
	 * O reprocesso de um evento da caixa do webhook (spec F4, D14): roda a operação no cliente já ligado, com a marca de {@code suspenso} que o evento levava quando
	 * chegou (guardada em {@code webhook_evento.suspenso}), mesmo que o cliente já tenha voltado a {@code ativo}: a mensagem da suspensão só se grava, nunca se responde.
	 */
	public static <T> T comSuspenso(boolean suspenso, Callable<T> operacao) {
		Escopo atual = ESCOPO.isBound() ? ESCOPO.get() : null;
		if (atual == null) {
			throw new IllegalStateException("Sem cliente no contexto");
		}
		if (atual.suspenso() == suspenso) {
			return chamar(operacao);
		}
		return ligar(new Escopo(atual.cliente(), atual.doPedido(), atual.camada(), atual.equipe(), suspenso), operacao);
	}

	/**
	 * O pedido de um membro da equipe (spec F4, D7): o filtro liga o cliente do pedido junto com quem está operando. Na instalação do membro é o cliente da
	 * instalação; com acesso (F4b), o cliente do acesso. Vale até a rota decidir outra coisa, como {@link #doPedido}.
	 */
	public static <T> T daEquipe(SessaoDaEquipe equipe, IdDoCliente cliente, Callable<T> operacao) {
		Escopo novo = new Escopo(cliente, true, false, equipe);
		if (ESCOPO.isBound() && ESCOPO.get().doPedido() && ESCOPO.get().equipe() == null) {
			// Só o cliente provisório do pedido (o que o filtro ligou antes de saber quem é): a sessão da equipe o substitui, sem mudar de cliente de forma explícita
			return ligar(novo, operacao);
		}
		return rodar(novo, operacao);
	}

	/**
	 * A camada da equipe (spec F4, D3): {@code app.tenant_id} vazio e {@code app.camada = 'equipe'}, só as tabelas do schema {@code equipe} respondem. Só roda sem
	 * contexto ligado (login, subida, linha de comando), de dentro de uma sessão da equipe sem acesso (o pedido de um membro na instalação dele) ou no lugar do
	 * cliente que o filtro ligou do token de uma rota sem sessão (o login com um {@code Authorization} que a rota nem usa, como {@link #naRota}). Dentro de sessão de
	 * cliente, de sessão de acesso ou com transação aberta: {@link IllegalStateException}. Só {@code base/equipe} e {@code base/cliente} a chamam.
	 */
	public static <T> T naCamadaDaEquipe(Callable<T> operacao) {
		Escopo atual = ESCOPO.isBound() ? ESCOPO.get() : null;
		if (atual != null && atual.camada()) {
			return chamar(operacao);
		}
		boolean provisorio = atual != null && atual.doPedido() && atual.equipe() == null;
		boolean membroNaInstalacao = atual != null && atual.equipe() != null && !atual.equipe().comAcesso();
		if (atual != null && !provisorio && !membroNaInstalacao) {
			throw new IllegalStateException("A camada da equipe não se abre dentro de uma sessão de cliente nem de uma sessão de acesso");
		}
		exigirSemTransacao();
		return ligar(new Escopo(null, false, true, atual == null ? null : atual.equipe()), operacao);
	}

	/**
	 * A camada da equipe aberta de dentro da sessão de acesso, só para o membro ver, encerrar ou trocar o <b>próprio</b> acesso (spec Suporte, S3, D8 e D9): a aba do "ver
	 * como" só tem o token de acesso. Fora de uma sessão de acesso, ou com transação aberta, {@link IllegalStateException}. Só {@code base/equipe} a chama.
	 */
	public static <T> T naCamadaDoProprioAcesso(Callable<T> operacao) {
		Escopo atual = ESCOPO.isBound() ? ESCOPO.get() : null;
		if (atual == null || atual.camada() || atual.equipe() == null || !atual.equipe().comAcesso()) {
			throw new IllegalStateException("Só a sessão de acesso da equipe abre a camada para ver, encerrar ou trocar o próprio acesso");
		}
		exigirSemTransacao();
		return ligar(new Escopo(null, false, true, atual.equipe()), operacao);
	}

	/**
	 * O caminho explícito da equipe para dentro de um cliente (spec F4, D3): só roda dentro de {@link #naCamadaDaEquipe}; liga o cliente e, ao sair, a conexão volta
	 * à camada. Fora dela, ou com transação aberta, {@link IllegalStateException}. Só {@code base/equipe} e {@code base/cliente} a chamam.
	 */
	public static <T> T entrarNoCliente(IdDoCliente cliente, Callable<T> operacao) {
		if (!ESCOPO.isBound() || !ESCOPO.get().camada()) {
			throw new IllegalStateException("Só se entra num cliente de dentro da camada da equipe");
		}
		exigirSemTransacao();
		return ligar(new Escopo(cliente, false, false, ESCOPO.get().equipe()), operacao);
	}

	/** Quem da equipe está operando, se for sessão da equipe (inclusive dentro da camada e do cliente acessado). */
	public static Optional<SessaoDaEquipe> equipe() {
		return ESCOPO.isBound() ? Optional.ofNullable(ESCOPO.get().equipe()) : Optional.empty();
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

	/** O cliente do webhook em curso está suspenso (spec F4, D14): grava a mensagem e para, sem responder, enviar nem gastar. */
	public static boolean suspenso() {
		return ESCOPO.isBound() && ESCOPO.get().suspenso();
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

	/** As chaves da conexão: o cliente (ou vazio) e a camada (ou vazio). Sem contexto: {@link SemClienteNoContexto}. */
	static Chaves chavesDaConexao() {
		if (!ESCOPO.isBound()) {
			throw new SemClienteNoContexto();
		}
		Escopo escopo = ESCOPO.get();
		String tenant = escopo.cliente() == null ? "" : Long.toString(escopo.cliente().valor());
		return new Chaves(tenant, escopo.camada() ? "equipe" : "");
	}

	private static <T> T rodar(Escopo escopo, Callable<T> operacao) {
		if (ESCOPO.isBound()) {
			if (!escopo.mesmoCliente(ESCOPO.get())) {
				throw new IllegalStateException("Já há um cliente no contexto: não se troca nem se aninha outro cliente");
			}
			return chamar(operacao);
		}
		exigirSemTransacao();
		return ligar(escopo, operacao);
	}

	private static void exigirSemTransacao() {
		if (TransactionSynchronizationManager.isActualTransactionActive()) {
			throw new IllegalStateException("Há uma transação aberta: o cliente não se liga no meio dela");
		}
	}

	private static <T> T ligar(Escopo escopo, Callable<T> operacao) {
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
