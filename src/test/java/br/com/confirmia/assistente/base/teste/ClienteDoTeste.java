package br.com.confirmia.assistente.base.teste;

import java.lang.reflect.Method;
import java.util.Optional;

import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.DynamicTestInvocationContext;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.InvocationInterceptor;
import org.junit.jupiter.api.extension.ReflectiveInvocationContext;
import org.junit.platform.commons.support.AnnotationSupport;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;

/**
 * Liga o cliente 1 (o da instalação) em volta de {@code @BeforeAll}, {@code @BeforeEach}, do teste, de {@code @AfterEach} e {@code @AfterAll}
 * (spec F2a): o {@code ScopedValue} do {@link ContextoDoCliente} vale só dentro da chamada, então é o interceptador que o abre. Liga como cliente do pedido
 * ({@code doPedido}, F4a): o MockMvc roda nesta thread, onde na produção não há contexto nenhum, e o filtro da equipe precisa poder abrir a camada. Sobrescreve-se com
 * {@link ComoCliente} na classe ou no método. A thread que o teste cria para a aplicação não herda o contexto: quem entrega trabalho a outra thread
 * usa {@code ContextoDoCliente.propagar} (é o que a produção faz).
 */
public class ClienteDoTeste implements InvocationInterceptor, AfterEachCallback {

	@Override
	public void afterEach(ExtensionContext extensao) {
		PostgresDeTeste.restaurarFalhas();
	}

	@Override
	public void interceptBeforeAllMethod(Invocation<Void> invocation, ReflectiveInvocationContext<Method> contexto, ExtensionContext extensao)
			throws Throwable {
		noCliente(invocation, extensao);
	}

	@Override
	public void interceptBeforeEachMethod(Invocation<Void> invocation, ReflectiveInvocationContext<Method> contexto, ExtensionContext extensao)
			throws Throwable {
		noCliente(invocation, extensao);
	}

	@Override
	public void interceptTestMethod(Invocation<Void> invocation, ReflectiveInvocationContext<Method> contexto, ExtensionContext extensao) throws Throwable {
		noCliente(invocation, extensao);
	}

	@Override
	public void interceptTestTemplateMethod(Invocation<Void> invocation, ReflectiveInvocationContext<Method> contexto, ExtensionContext extensao)
			throws Throwable {
		noCliente(invocation, extensao);
	}

	@Override
	public <T> T interceptTestFactoryMethod(Invocation<T> invocation, ReflectiveInvocationContext<Method> contexto, ExtensionContext extensao)
			throws Throwable {
		return noCliente(invocation, extensao);
	}

	@Override
	public void interceptDynamicTest(Invocation<Void> invocation, DynamicTestInvocationContext contexto, ExtensionContext extensao) throws Throwable {
		noCliente(invocation, extensao);
	}

	@Override
	public void interceptAfterEachMethod(Invocation<Void> invocation, ReflectiveInvocationContext<Method> contexto, ExtensionContext extensao)
			throws Throwable {
		noCliente(invocation, extensao);
	}

	@Override
	public void interceptAfterAllMethod(Invocation<Void> invocation, ReflectiveInvocationContext<Method> contexto, ExtensionContext extensao)
			throws Throwable {
		noCliente(invocation, extensao);
	}

	private static <T> T noCliente(Invocation<T> invocation, ExtensionContext extensao) throws Throwable {
		var cliente = new IdDoCliente(clienteDe(extensao));
		var falha = new Throwable[1];
		// doPedido: o cliente provisório do pedido, como o filtro o liga; o MockMvc roda na thread do teste, e a camada da equipe (login, filtro da sessão da equipe) o substitui
		T resultado = ContextoDoCliente.doPedido(cliente, () -> {
			try {
				return invocation.proceed();
			}
			catch (Throwable erro) {
				falha[0] = erro;
				return null;
			}
		});
		if (falha[0] != null) {
			throw falha[0];
		}
		return resultado;
	}

	private static long clienteDe(ExtensionContext extensao) {
		Optional<ComoCliente> anotacao = extensao.getElement().flatMap(e -> AnnotationSupport.findAnnotation(e, ComoCliente.class));
		if (anotacao.isEmpty()) {
			anotacao = extensao.getTestClass().flatMap(c -> AnnotationSupport.findAnnotation(c, ComoCliente.class));
		}
		return anotacao.map(ComoCliente::value).orElse(PostgresDeTeste.CLIENTE_DO_TESTE);
	}
}
