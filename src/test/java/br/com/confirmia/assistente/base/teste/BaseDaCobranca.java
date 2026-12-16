package br.com.confirmia.assistente.base.teste;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.function.Supplier;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Base dos testes da cobrança (spec A): a base do cadastro por e-mail (carteiro falso, ATENDIMENTO, dono da equipe) com a régua {@code ativa}, o Asaas e o webhook ligados sobre o
 * {@link AsaasFalso} no loopback, a chave e o token SINTÉTICOS, o relógio em 20/11/2026 10:00 e os dois planos semeados (os números dos preços são de TESTE: o código não os conhece).
 * Cada teste começa com o falso zerado.
 */
@TestPropertySource(properties = {"assistente.cobranca.regua.modo=ativa", "assistente.cobranca.asaas.ativo=true", "assistente.cobranca.webhook.ativo=true",
		"assistente.cobranca.asaas.api-key=" + AsaasFalso.CHAVE, "assistente.cobranca.webhook.token=" + BaseDaCobranca.TOKEN,
		"assistente.cobranca.asaas.prazo=2s",
		"assistente.cobranca.webhook.reprocesso.prazo=10m", "assistente.email.segundo-plano=false"})
public abstract class BaseDaCobranca extends BaseDoCadastro {

	public static final String TOKEN = "token-sintetico-do-webhook-do-asaas-0001";
	protected static final AsaasFalso ASAAS = new AsaasFalso();
	protected static final long MENSAL = 29_700;
	protected static final long ANUAL = 267_300;

	@DynamicPropertySource
	static void asaas(DynamicPropertyRegistry registro) {
		registro.add("assistente.cobranca.asaas.url", ASAAS::urlBase);
	}

	@BeforeEach
	void prepararACobranca() {
		ASAAS.reiniciar();
		relogio.definir(LocalDateTime.of(2026, 11, 20, 10, 0));
		naCamada(j -> j.sql("INSERT INTO equipe.plano (codigo, nome, ativo) VALUES ('estetica-essencial', 'Essencial de teste', true), "
				+ "('marcenaria-essencial', 'Marcenaria de teste', false)").update());
		naCamada(j -> j.sql("INSERT INTO equipe.preco_do_plano (plano_id, periodicidade, valor_centavos, vigente_desde, motivo, criado_em) VALUES "
				+ "(1, 'mensal', " + MENSAL + ", '2026-01-01T00:00:00-03:00', 'preço de teste', now()), (1, 'anual', " + ANUAL
				+ ", '2026-01-01T00:00:00-03:00', 'preço de teste', now()), "
				+ "(2, 'mensal', 39700, '2026-01-01T00:00:00-03:00', 'preço de teste', now()), (2, 'anual', 357300, '2026-01-01T00:00:00-03:00', 'preço de teste', now())")
				.update());
	}

	/** Um cliente ativo, criado pela equipe, com a conta de cobrança (documento e e-mail) que a aprovação criaria. */
	protected ClienteCriado clienteComConta(String nome, String email) {
		var c = criarCliente(nome, email);
		naCamada(j -> j.sql(
				"INSERT INTO equipe.conta (cliente_id, razao_social, documento, email_cobranca, criado_em, atualizado_em) VALUES (?, ?, '11.222.333/0001-81', ?, now(), now())")
				.params(c.clienteId(), nome + " Ltda", email).update());
		return c;
	}

	/** Grava uma versão dos dados cadastrais com o telefone do responsável (a AS3 o exige para gerar o link do cartão). */
	protected void comTelefone(long cliente, String telefone) {
		var r = naEquipe("PUT", "/api/equipe/clientes/" + cliente + "/dados-cadastrais", json("responsavel_telefone", telefone));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
	}

	/** Como {@link #clienteComConta}, com o telefone do responsável gravado (o checkout do cartão o exige, spec AS3). */
	protected ClienteCriado clienteComContaETelefone(String nome, String email) {
		var c = clienteComConta(nome, email);
		comTelefone(c.clienteId(), "11987654321");
		return c;
	}

	protected MvcResult naEquipe(String metodo, String url, String corpo) {
		return enviar(metodo, url, tokenDaEquipe(), corpo);
	}

	/** Cria a assinatura no plano de estética, mensal, com o teste até a data dada; confere o 201. */
	protected long assinar(long cliente, String testeAte) {
		var r = naEquipe("POST", "/api/equipe/clientes/" + cliente + "/assinatura",
				json("plano", "estetica-essencial", "periodicidade", "mensal", "teste_ate", testeAte));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		return corpo(r).get("assinatura_id").asLong();
	}

	@org.springframework.beans.factory.annotation.Autowired
	private br.com.confirmia.assistente.base.equipe.cobranca.ReguaDaCobranca regua;

	/** A régua, chamada direto (sem contexto ligado: ela abre a camada sozinha). */
	protected br.com.confirmia.assistente.base.equipe.cobranca.ReguaDaCobranca.Volta voltaDaRegua() {
		return ForaDoContexto.chamar(() -> regua.volta());
	}

	protected String estadoDaAssinatura(long assinatura) {
		return escalarNaCamada(String.class, "SELECT estado FROM equipe.assinatura WHERE id = ?", assinatura);
	}

	protected String situacao(long cliente) {
		return escalarNoCliente(cliente, String.class, "SELECT situacao FROM cliente");
	}

	protected void hoje(int ano, int mes, int dia) {
		relogio.definir(LocalDateTime.of(ano, mes, dia, 10, 0));
	}

	/** Espera (até 5 s) uma condição que outra thread vai cumprir (o tratamento do webhook roda depois do 200). */
	protected static void esperar(String o_que, Supplier<Boolean> condicao) {
		long limite = System.nanoTime() + 5_000_000_000L;
		while (System.nanoTime() < limite) {
			if (condicao.get()) {
				return;
			}
			try {
				Thread.sleep(25);
			}
			catch (InterruptedException interrompido) {
				Thread.currentThread().interrupt();
				break;
			}
		}
		throw new AssertionError("Não aconteceu a tempo: " + o_que);
	}
}
