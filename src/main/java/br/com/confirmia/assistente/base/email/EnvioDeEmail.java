package br.com.confirmia.assistente.base.email;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;

import br.com.confirmia.assistente.base.email.CotaDeEmail.Classe;
import br.com.confirmia.assistente.base.erro.ErroHttp;

/**
 * O caminho do e-mail que sai da aplicação (spec C, C2, D17): confere a cota, entrega pelo carteiro e conta. Envio síncrono, com prazo, dentro da rota: se não entrega, a rota
 * responde {@code 503 email_indisponivel} e a pessoa tenta de novo (nada de fila em memória). Quando um período passa de 80%, avisa a equipe
 * ({@code assistente.conta.email-da-equipe}) pela reserva da cota.
 */
@Component
public class EnvioDeEmail {

	/** O detalhe do 503 que o painel conhece. */
	public static final String INDISPONIVEL = "email_indisponivel";

	private static final Logger LOG = LoggerFactory.getLogger("assistente");

	private final CarteiroDeEmail carteiro;
	private final CotaDeEmail cota;
	private final String emailDaEquipe;
	private final boolean segundoPlano;
	private final ExecutorService executor = Executors.newFixedThreadPool(2, r -> {
		var thread = new Thread(r, "envio-de-email");
		thread.setDaemon(true);
		return thread;
	});

	EnvioDeEmail(CarteiroDeEmail carteiro, CotaDeEmail cota, @Value("${assistente.conta.email-da-equipe:}") String emailDaEquipe,
			@Value("${assistente.email.segundo-plano:true}") boolean segundoPlano) {
		this.carteiro = carteiro;
		this.cota = cota;
		this.emailDaEquipe = emailDaEquipe.strip();
		this.segundoPlano = segundoPlano;
	}

	@PreDestroy
	void parar() {
		executor.shutdown();
	}

	/**
	 * O carteiro está ligado e a cota desta classe ainda tem lugar? Confere-se <b>antes</b> de contar tentativa e de qualquer trabalho caro (spec C, C2, D16): o resultado não depende de
	 * quem pede nem de o e-mail existir.
	 */
	public boolean disponivel(Classe classe) {
		return carteiro.ligado() && cota.cabe(classe);
	}

	/**
	 * Envia sem segurar a resposta (spec C, C2, D16): "esqueci a senha" e o reenvio respondem {@code 202} igual exista ou não a conta, e o tempo do envio ao provedor não pode denunciar
	 * quem existe. Uma falha só loga (sem destinatário) e chama {@code aoFalhar}, que desfaz o que o link gravou; as contagens de taxa ficam. Com {@code assistente.email.segundo-plano=false}
	 * (os testes) roda na hora.
	 */
	public void enviarEmSegundoPlano(Email email, Classe classe, Runnable aoFalhar) {
		Runnable tarefa = () -> {
			try {
				enviar(email, classe);
			}
			catch (RuntimeException falhou) {
				LOG.warn("E-mail {} não saiu (resposta já dada)", email.chaveDeIdempotencia());
				try {
					aoFalhar.run();
				}
				catch (RuntimeException semDesfazer) {
					LOG.warn("Não desfez o link do e-mail {}", email.chaveDeIdempotencia());
				}
			}
		};
		if (segundoPlano) {
			executor.execute(tarefa);
		}
		else {
			tarefa.run();
		}
	}

	public boolean ligado() {
		return carteiro.ligado();
	}

	/** {@code 503 email_indisponivel} se o carteiro está desligado, a cota acabou ou o provedor não entregou. */
	public void enviar(Email email, Classe classe) {
		if (!carteiro.ligado() || !cota.cabe(classe)) {
			throw new ErroHttp(503, INDISPONIVEL);
		}
		try {
			carteiro.enviar(email);
		}
		catch (FalhaNoEnvio falha) {
			// Já logada pelo carteiro quando o provedor recusou; aqui só o desfecho, sem destinatário
			LOG.warn("E-mail {} não foi entregue: {}", email.chaveDeIdempotencia(), falha.getMessage());
			throw new ErroHttp(503, INDISPONIVEL);
		}
		// O e-mail já saiu: se a contagem da cota falha (banco), quem chamou não pode achar que ele não foi entregue e mandar de novo (spec J)
		try {
			for (String periodo : cota.registrar()) {
				avisarAEquipe(periodo);
			}
		}
		catch (RuntimeException semContar) {
			LOG.warn("E-mail {} entregue, mas a cota não foi contada: {}", email.chaveDeIdempotencia(), semContar.getClass().getSimpleName());
		}
	}

	/**
	 * Avisa a equipe ({@code assistente.conta.email-da-equipe}) de um acontecimento do cadastro, pela reserva da cota (D20). Nunca falha para quem chama: sem endereço configurado, sem
	 * carteiro ou sem cota devolve falso (o aviso é só um conforto; a fila mostra o cadastro de qualquer jeito).
	 */
	public boolean avisarAEquipe(Function<String, Email> modelo) {
		return avisarAEquipe(modelo, Classe.OPERACAO);
	}

	/** Como {@link #avisarAEquipe(Function)}, na classe de cota dada (o aviso de lead novo usa {@link Classe#LEAD}). */
	public boolean avisarAEquipe(Function<String, Email> modelo, Classe classe) {
		if (emailDaEquipe.isEmpty()) {
			return false;
		}
		try {
			enviar(modelo.apply(emailDaEquipe), classe);
			return true;
		}
		catch (ErroHttp semEnvio) {
			LOG.warn("O aviso à equipe não saiu");
			return false;
		}
	}

	/**
	 * Como {@link #avisarAEquipe(Function)}, mas sem segurar a resposta de quem chamou (o aviso de lead novo da rota pública, spec LD, P6): sai numa thread de fundo, ou na hora com
	 * {@code assistente.email.segundo-plano=false} (os testes). Nunca falha para quem chama.
	 */
	public void avisarAEquipeEmSegundoPlano(Function<String, Email> modelo) {
		avisarAEquipeEmSegundoPlano(modelo, Classe.OPERACAO);
	}

	public void avisarAEquipeEmSegundoPlano(Function<String, Email> modelo, Classe classe) {
		Runnable tarefa = () -> {
			try {
				avisarAEquipe(modelo, classe);
			}
			catch (RuntimeException semAviso) {
				LOG.warn("O aviso à equipe não saiu");
			}
		};
		if (segundoPlano) {
			executor.execute(tarefa);
		}
		else {
			tarefa.run();
		}
	}

	private void avisarAEquipe(String periodo) {
		if (emailDaEquipe.isEmpty()) {
			return;
		}
		boolean diario = periodo.startsWith("dia:");
		try {
			enviar(ModelosDeEmail.avisoDaCota(emailDaEquipe, periodo, diario ? cota.limiteDiario() : cota.limiteMensal()), Classe.OPERACAO);
		}
		catch (ErroHttp semReserva) {
			LOG.warn("O aviso da cota de e-mail à equipe não saiu");
		}
	}
}
