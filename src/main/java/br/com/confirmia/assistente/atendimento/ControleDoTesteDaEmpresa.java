package br.com.confirmia.assistente.atendimento;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.tempo.Monotonico;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * Um teste de integração por vez, e um a cada {@value #INTERVALO_S} s por instalação (rotas.py:917-920, :994-1000, :1024-1028). A
 * conferência e a marcação são atômicas (o trecho sem {@code await} do Python): de dez pedidos simultâneos só um passa. O intervalo conta
 * desde o início do anterior, mesmo que ele tenha falhado.
 */
@Component
@NoPerfilAtendimento
public class ControleDoTesteDaEmpresa {

	public static final long INTERVALO_S = 10;

	private final Monotonico monotonico;
	private boolean emAndamento;
	private Long ultimoInicio;

	ControleDoTesteDaEmpresa(Monotonico monotonico) {
		this.monotonico = monotonico;
	}

	/** Reserva o teste ou lança o 429 {@code Aguarde o teste anterior terminar}. */
	public synchronized void iniciar() {
		long agora = monotonico.nanos();
		if (emAndamento || (ultimoInicio != null && agora - ultimoInicio < INTERVALO_S * 1_000_000_000L)) {
			throw new ErroHttp(429, "Aguarde o teste anterior terminar");
		}
		emAndamento = true;
		ultimoInicio = agora;
	}

	public synchronized void terminar() {
		emAndamento = false;
	}

	/** Gancho de teste: esquece o último início. */
	public synchronized void zerar() {
		emAndamento = false;
		ultimoInicio = null;
	}
}
