package br.com.confirmia.assistente.base.email;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * A cota do plano do provedor (spec C, C2, D17): 90 por dia e 2.900 por mês (o plano grátis dá 100 e 3.000; a margem fica para os e-mails manuais da equipe), contados no banco
 * pelo fuso do {@link Clock}. Os e-mails do cadastro (verificação, "já tem conta", redefinição, convite) param no limite; os da operação (aviso à equipe, conta ativada, recusa) usam a
 * reserva de 10 por dia (e 100 por mês) acima dele, porque sem eles a operação para. A 80% de cada período sai um {@code WARN} e um aviso à equipe, uma vez por período.
 */
@Component
public class CotaDeEmail {

	/** De que lado da cota um e-mail conta. */
	public enum Classe {
		CADASTRO, OPERACAO,
		/** O aviso de lead novo do site: para antes do limite do dia, deixando {@code reserva-clientes} e-mails para verificação, senha e convite dos clientes. */
		LEAD
	}

	private static final Logger LOG = LoggerFactory.getLogger("assistente");
	private static final double ALERTA = 0.8;

	private final ContadorDeEnvios contador;
	private final Clock relogio;
	private final int limiteDiario;
	private final int limiteMensal;
	private final int reservaDiaria;
	private final int reservaMensal;
	private final int reservaDeClientes;

	CotaDeEmail(ContadorDeEnvios contador, Clock relogio, int limiteDiario, int limiteMensal, int reservaDiaria, int reservaMensal) {
		this(contador, relogio, limiteDiario, limiteMensal, reservaDiaria, reservaMensal, 30);
	}

	@org.springframework.beans.factory.annotation.Autowired
	CotaDeEmail(ContadorDeEnvios contador, Clock relogio, @Value("${assistente.email.limite-diario:90}") int limiteDiario,
			@Value("${assistente.email.limite-mensal:2900}") int limiteMensal, @Value("${assistente.email.reserva-diaria:10}") int reservaDiaria,
			@Value("${assistente.email.reserva-mensal:100}") int reservaMensal,
			@Value("${assistente.email.reserva-clientes:30}") int reservaDeClientes) {
		this.reservaDeClientes = reservaDeClientes;
		this.contador = contador;
		this.relogio = relogio;
		this.limiteDiario = limiteDiario;
		this.limiteMensal = limiteMensal;
		this.reservaDiaria = reservaDiaria;
		this.reservaMensal = reservaMensal;
	}

	/** Ainda cabe um e-mail desta classe hoje e neste mês? */
	public boolean cabe(Classe classe) {
		boolean operacao = classe == Classe.OPERACAO;
		int teto = classe == Classe.LEAD ? limiteDiario - reservaDeClientes : limiteDiario + (operacao ? reservaDiaria : 0);
		return contador.enviadosDesde(inicioDoDia()) < teto
				&& contador.enviadosDesde(inicioDoMes()) < limiteMensal + (operacao ? reservaMensal : 0);
	}

	/**
	 * Conta o e-mail enviado e diz o período que acabou de passar de 80% pela primeira vez ({@code dia:...} ou {@code mes:...}), ou nada. O {@code WARN} sai aqui; o aviso à equipe é de
	 * quem chama (ele precisa do carteiro).
	 */
	public java.util.List<String> registrar() {
		contador.registrarEnvio();
		var avisos = new java.util.ArrayList<String>();
		long hoje = contador.enviadosDesde(inicioDoDia());
		if (hoje >= ALERTA * limiteDiario && contador.marcarAviso("dia:" + LocalDate.now(relogio))) {
			LOG.warn("Cota diária de e-mail a {} de {}", hoje, limiteDiario);
			avisos.add("dia:" + LocalDate.now(relogio));
		}
		long mes = contador.enviadosDesde(inicioDoMes());
		if (mes >= ALERTA * limiteMensal && contador.marcarAviso("mes:" + LocalDate.now(relogio).withDayOfMonth(1))) {
			LOG.warn("Cota mensal de e-mail a {} de {}", mes, limiteMensal);
			avisos.add("mes:" + LocalDate.now(relogio).withDayOfMonth(1));
		}
		return avisos;
	}

	public int limiteDiario() {
		return limiteDiario;
	}

	public int limiteMensal() {
		return limiteMensal;
	}

	private Instant inicioDoDia() {
		return LocalDate.now(relogio).atStartOfDay(relogio.getZone()).toInstant();
	}

	private Instant inicioDoMes() {
		return LocalDate.now(relogio).withDayOfMonth(1).atStartOfDay(relogio.getZone()).toInstant();
	}
}
