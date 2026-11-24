package br.com.confirmia.assistente.canal;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.time.Clock;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;

import br.com.confirmia.assistente.base.concorrencia.LocksDeConversa;
import br.com.confirmia.assistente.base.tempo.Monotonico;
import br.com.confirmia.assistente.base.config.Perfil;
import br.com.confirmia.assistente.base.whatsapp.CanalDoNumero;
import br.com.confirmia.assistente.base.whatsapp.Envio;
import br.com.confirmia.assistente.base.whatsapp.NumeroDoCanal;

/**
 * Spec 16, D17: o unico desvio de teste do "troca a Evolution, nunca o canal". Um {@code @Primary} so de teste que delega ao canal real
 * (Canais) e devolve o {@link Envio} (ou lanca a excecao) roteirizado no {@code enviarTexto}/{@code enviarTextoSemLock}. Serve aos casos em
 * que a conexao do sendText "nem abre" ({@code new Envio(false, null)} puro) e ao da excecao inesperada do canal: com uma URL so a
 * EvolutionFalsa nao consegue recusar a conexao do sendText e aceitar a do whatsappNumbers. Continua sem rede fora do loopback: o que nao
 * e roteirizado vai ao canal real, que fala so com a falsa. O roteiro roteirizado NAO chega a falsa (nao ha sendText registrado).
 *
 * <p>
 * Interface esperada da producao: {@code Canais} nao e final e o construtor com os 9 argumentos (url, chave, perfil, jdbc, relogio,
 * monotonico, emDuvida, locks, ambiente) fica acessivel ao pacote {@code canal}.
 */
public class CanaisComRoteiro extends Canais {

	/** Cada elemento e um {@link Envio} ou uma {@link RuntimeException} (lancada), consumido em ordem, um por chamada de envio. */
	public final Queue<Object> roteiro = new ConcurrentLinkedQueue<>();
	/** Os jids dos envios que o roteiro interceptou (nao chegam a Evolution falsa). */
	public final List<String> interceptados = new CopyOnWriteArrayList<>();

	CanaisComRoteiro(String url, String chave, Perfil perfil, JdbcClient jdbc, Clock relogio, Monotonico monotonico,
			EnviosEmDuvida emDuvida, LocksDeConversa locks, Environment ambiente) {
		super(url, chave, perfil, jdbc, relogio, monotonico, emDuvida, locks, ambiente);
	}

	public void zerar() {
		roteiro.clear();
		interceptados.clear();
	}

	@Override
	public CanalDoNumero doNumero(NumeroDoCanal numero) {
		CanalDoNumero real = super.doNumero(numero);
		return (CanalDoNumero) Proxy.newProxyInstance(CanalDoNumero.class.getClassLoader(), new Class<?>[]{CanalDoNumero.class},
				(proxy, metodo, args) -> {
					if ((metodo.getName().equals("enviarTexto") || metodo.getName().equals("enviarTextoSemLock")) && !roteiro.isEmpty()) {
						Object item = roteiro.poll();
						if (item != null) {
							interceptados.add(String.valueOf(args[0]));
							if (item instanceof RuntimeException erro) {
								throw erro;
							}
							return item;
						}
					}
					try {
						return metodo.invoke(real, args);
					}
					catch (InvocationTargetException erro) {
						throw erro.getCause();
					}
				});
	}

	@TestConfiguration
	public static class Config {

		@Bean
		@Primary
		CanaisComRoteiro canaisComRoteiro(@Value("${assistente.evolution-url:}") String url,
				@Value("${assistente.evolution-key:}") String chave, Perfil perfil, JdbcClient jdbc, Clock relogio,
				Monotonico monotonico, EnviosEmDuvida emDuvida, LocksDeConversa locks, Environment ambiente) {
			return new CanaisComRoteiro(url, chave, perfil, jdbc, relogio, monotonico, emDuvida, locks, ambiente);
		}
	}
}
