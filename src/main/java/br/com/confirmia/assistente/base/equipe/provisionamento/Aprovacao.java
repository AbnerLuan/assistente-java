package br.com.confirmia.assistente.base.equipe.provisionamento;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.cliente.SessaoDaEquipe;
import br.com.confirmia.assistente.base.email.CotaDeEmail.Classe;
import br.com.confirmia.assistente.base.email.EnvioDeEmail;
import br.com.confirmia.assistente.base.email.ModelosDeEmail;
import br.com.confirmia.assistente.base.equipe.cobranca.Cobranca;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.termos.DocumentosVigentes;
import br.com.confirmia.assistente.base.termos.RegistroDeAceites;
import br.com.confirmia.assistente.base.texto.SecoesDaBase;
import br.com.confirmia.assistente.base.whatsapp.Telefones;

/**
 * A fila de aprovação da equipe (spec C, C3, D10 e D20): os clientes {@code pendente} com o resumo do formulário, a ficha de um cadastro, aprovar e recusar. A equipe lê o cliente
 * pelo caminho explícito da F4 ({@code naCamadaDaEquipe} e {@code entrarNoCliente}): o que é do cliente (formulário, aceites, usuário) sai do RLS dele, o que é da equipe
 * ({@code equipe.ativacao}) sai da camada. Aprovar chama a liberação da C1 e manda o e-mail "conta ativada"; recusar manda o e-mail neutro, sem o motivo interno. O e-mail é um conforto:
 * se não sai, a decisão vale (a rota diz se saiu). Logs só com ids.
 */
@Component
public class Aprovacao {

	private static final Logger LOG = LoggerFactory.getLogger("assistente");
	private static final int LIMITE_DA_FILA = 200;
	private static final long DIAS_DO_RITMO = 7;
	/** O código do "próximo passo da equipe" depois de aprovar (spec K1, G4); o texto e o botão são do painel. */
	public static final String PASSO_APLICAR_MODELO = "aplicar_modelo";
	/** O modelo já foi aplicado, mas a base ainda não tem "Serviços e preços" (spec U5, U13). */
	public static final String PASSO_PREENCHER_SERVICOS = "preencher_servicos";

	/** A pessoa que se cadastrou (o primeiro usuário do cliente). */
	public record Responsavel(String nome, String email) {
	}

	/** Um cadastro da fila ou a ficha dele. {@code motivoDaRecusa} só existe para a equipe, em cadastro recusado. */
	public record Cadastro(long id, String nome, String situacao, String origem, String nicho, String criadoEm, @Nullable String aprovadoEm,
			@Nullable String recusadoEm, @Nullable String motivoDaRecusa, @Nullable String aprovadoPor, Responsavel responsavel,
			FormularioDeAtivacao.Formulario formulario,
			List<RegistroDeAceites.Aceite> aceites, boolean aceitesEmDia, boolean abaixoDoCriterio, boolean baseDaIaPreenchida) {
	}

	/** A fila: os pendentes do mais antigo ao mais novo e quantos foram aprovados nos últimos 7 dias. */
	public record Fila(int aprovadosNaSemana, List<Cadastro> cadastros) {
	}

	/** Os aprovados dos últimos 7 dias, os mais recentes primeiro (a mesma conta do {@code aprovadosNaSemana}). */
	public Fila aprovados() {
		return ContextoDoCliente.naCamadaDaEquipe(() -> {
			var desde = desdeDoRitmo();
			var cadastros = ativacoes.aprovadasDesde(desde, LIMITE_DA_FILA).stream().map(this::carregar).flatMap(Optional::stream).toList();
			return new Fila(ativacoes.aprovadosDesde(desde), cadastros);
		});
	}

	/** O desfecho de aprovar ou recusar: o e-mail ao cliente saiu? */
	public record Decisao(boolean emailEnviado) {
	}

	private final RepositorioDeAtivacao ativacoes;
	private final Provisionamento provisionamento;
	private final FormularioDeAtivacao formulario;
	private final RegistroDeAceites aceites;
	private final DocumentosVigentes termos;
	private final JdbcClient jdbc;
	private final EnvioDeEmail envio;
	private final LinksDaConta links;
	private final Clock relogio;
	private final ObjectProvider<Cobranca> cobranca;
	private final ApplicationEventPublisher eventos;
	private final boolean cartaoNaAtivacao;
	/** O WhatsApp da empresa (só dígitos), para o "fale com a gente" do e-mail; nulo se não configurado ou inválido. */
	private final @Nullable String suporteWhatsapp;

	Aprovacao(RepositorioDeAtivacao ativacoes, Provisionamento provisionamento, FormularioDeAtivacao formulario, RegistroDeAceites aceites,
			DocumentosVigentes termos,
			JdbcClient jdbc, EnvioDeEmail envio, LinksDaConta links, Clock relogio, ObjectProvider<Cobranca> cobranca, ApplicationEventPublisher eventos,
			@Value("${assistente.cobranca.cartao-na-ativacao:false}") boolean cartaoNaAtivacao,
			@Value("${assistente.painel-cliente.suporte-whatsapp:}") String suporteWhatsapp) {
		this.ativacoes = ativacoes;
		this.provisionamento = provisionamento;
		this.formulario = formulario;
		this.aceites = aceites;
		this.termos = termos;
		this.jdbc = jdbc;
		this.envio = envio;
		this.links = links;
		this.relogio = relogio;
		this.cobranca = cobranca;
		this.eventos = eventos;
		this.cartaoNaAtivacao = cartaoNaAtivacao;
		this.suporteWhatsapp = suporteWhatsapp.strip().matches("[0-9]{10,15}") ? suporteWhatsapp.strip() : null;
	}

	/** Os clientes {@code pendente}, do mais antigo ao mais novo (D10). Só a equipe na instalação dela chega aqui (a rota confere). */
	public Fila fila() {
		return ContextoDoCliente.naCamadaDaEquipe(() -> {
			// A situação é do cliente (outro contexto): o filtro vem antes do limite, lendo as ativações sem decisão em lotes até juntar os pendentes que cabem na fila
			var cadastros = new java.util.ArrayList<Cadastro>();
			int pular = 0;
			while (cadastros.size() < LIMITE_DA_FILA) {
				var lote = ativacoes.semDecisao(LIMITE_DA_FILA, pular);
				lote.stream().map(this::carregar).flatMap(Optional::stream).filter(c -> "pendente".equals(c.situacao()))
						.limit(LIMITE_DA_FILA - cadastros.size())
						.forEach(cadastros::add);
				if (lote.size() < LIMITE_DA_FILA) {
					break;
				}
				pular += LIMITE_DA_FILA;
			}
			return new Fila(ativacoes.aprovadosDesde(desdeDoRitmo()), cadastros);
		});
	}

	/** A ficha de um cadastro (de qualquer situação, desde que tenha ativação): {@code 404} se não existe. */
	public Cadastro ficha(long clienteId) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> ativacoes.registroDoCliente(clienteId).flatMap(this::carregar)
				.orElseThrow(() -> new ErroHttp(404, "Cadastro não encontrado")));
	}

	/** O cadastro de um cliente, se ele tem ativação (o cliente da instalação e o criado antes da ativação não têm). */
	public Optional<Cadastro> doCliente(long clienteId) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> ativacoes.registroDoCliente(clienteId).flatMap(this::carregar));
	}

	/** O que o "próximo passo" lê de cada número do cliente (spec U5, U13): o segmento gravado, as instruções, a base e se o modelo já foi aplicado. */
	public record ConfigDoNumero(@Nullable String nicho, @Nullable Integer nichoVersao, @Nullable String instrucoes, @Nullable String base,
			boolean modeloAplicado) {
	}

	/** As configurações dos números ativos de um cliente aprovado e ativo (de dentro dele, como o resto da ficha); vazio se ainda não há número ou o cadastro não está nesse ponto. */
	public List<ConfigDoNumero> configsParaOProximoPasso(Cadastro cadastro) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> ContextoDoCliente.entrarNoCliente(new IdDoCliente(cadastro.id()),
				() -> jdbc.sql(
						"SELECT c.nicho, c.nicho_versao, c.ia_instrucoes, c.ia_base, c.nicho_aplicado_em IS NOT NULL AS aplicado FROM atendimento_config c "
								+ "JOIN numero n ON n.id = c.numero_id WHERE n.ativo ORDER BY c.numero_id")
						.query((rs, i) -> new ConfigDoNumero(rs.getString("nicho"), (Integer) rs.getObject("nicho_versao"), rs.getString("ia_instrucoes"),
								rs.getString("ia_base"),
								rs.getBoolean("aplicado")))
						.list()));
	}

	/**
	 * Os outros cadastros com o mesmo WhatsApp no formulário (spec U, D8): só um aviso para a equipe decidir na aprovação, nunca bloqueia. Compara o celular já normalizado
	 * ({@code 55} + 11 dígitos), então um formulário salvo antes da normalização também conta.
	 */
	public List<Cadastro> comOMesmoWhatsapp(Cadastro cadastro) {
		String procurado = celularDe(cadastro);
		if (procurado == null) {
			return List.of();
		}
		return ContextoDoCliente.naCamadaDaEquipe(() -> ativacoes.idsComDadosExceto(cadastro.id()).stream().map(ativacoes::registroDoCliente)
				.flatMap(Optional::stream).map(this::carregar).flatMap(Optional::stream).filter(outro -> procurado.equals(celularDe(outro))).toList());
	}

	private static @Nullable String celularDe(Cadastro cadastro) {
		String texto = cadastro.formulario().respostas().get(FormularioDeAtivacao.WHATSAPP);
		return texto == null ? null : Telefones.celular(texto);
	}

	/** Quantos cadastros foram aprovados nos últimos 7 dias. */
	public int aprovadosNaSemana() {
		return ativacoes.aprovadosDesde(desdeDoRitmo());
	}

	/**
	 * Aprova o cadastro (D10): precisa estar {@code pendente} com o formulário enviado ({@code 409} senão). Libera o cliente (permissões da D13, conta de cobrança com a razão social e o
	 * documento do formulário, auditoria), cria a assinatura em teste de 30 dias no plano escolhido (spec B; {@code 422} com loc {@code plano} se ele não vale, e nada é aprovado)
	 * e manda "conta ativada" ao responsável. O "no máximo 5 por semana" só avisa na fila: a rota não recusa o sexto.
	 */
	public Decisao aprovar(long clienteId, SessaoDaEquipe membro, String plano) {
		var cadastro = ficha(clienteId);
		if (!"pendente".equals(cadastro.situacao())) {
			throw new ErroHttp(409, "O cliente não está pendente ou já foi aprovado ou recusado");
		}
		var respostas = cadastro.formulario().respostas();
		if (cadastro.formulario().estado() != FormularioDeAtivacao.Estado.ENVIADO) {
			throw new ErroHttp(409, "formulario_nao_enviado");
		}
		String razaoSocial = respostas.get(FormularioDeAtivacao.RAZAO_SOCIAL);
		String documento = respostas.get(FormularioDeAtivacao.DOCUMENTO);
		if (razaoSocial == null || razaoSocial.isBlank() || documento == null || documento.isBlank()) {
			throw new ErroHttp(409, "formulario_incompleto");
		}
		if (cartaoNaAtivacao && !ContextoDoCliente.naCamadaDaEquipe(() -> cobranca.getObject().cartaoOuCortesia(clienteId))) {
			// Spec A, A4 (D9): com a chave ligada, a aprovação espera o cartão confirmado pelo Asaas ou a cortesia
			throw new ErroHttp(409, "cobranca_pendente");
		}
		// Spec B: a assinatura em teste nasce na mesma transação da aprovação, pelo mesmo caminho do "Criar assinatura" (se uma falha, a outra desfaz)
		boolean emTeste = cobranca.getObject().aprovarComAssinatura(clienteId, plano, new Cobranca.Quem(membro.membroId(), membro.login()),
				() -> provisionamento.aprovar(clienteId, membro, razaoSocial, documento, cadastro.responsavel().email(),
						respostas.get(FormularioDeAtivacao.NOME_DA_CLINICA)));
		nascerOAgente(clienteId, cadastro.nicho());
		return new Decisao(avisarOCliente(ModelosDeEmail.contaAtivada(cadastro.responsavel().email(), cadastro.responsavel().nome(), links.entrar(),
				"ativada:" + clienteId, emTeste, suporteWhatsapp), clienteId));
	}

	/**
	 * Spec I3: o agente dos números que o cliente já tem nasce do modelo do segmento publicado ({@link ClienteAprovado}, tratado no atendimento). Os números conectados depois
	 * nascem ao serem criados. Nunca desfaz a aprovação: uma falha vira aviso no log.
	 */
	private void nascerOAgente(long clienteId, String segmento) {
		try {
			ContextoDoCliente.naCamadaDaEquipe(() -> ContextoDoCliente.entrarNoCliente(new IdDoCliente(clienteId), () -> {
				eventos.publishEvent(new ClienteAprovado(clienteId, segmento));
				return null;
			}));
		}
		catch (RuntimeException falha) {
			LOG.warn("O agente do cliente {} não nasceu na aprovação ({})", clienteId, falha.getClass().getSimpleName());
		}
	}

	/** Recusa o cadastro com o motivo (3 a 500 caracteres, que a rota confere): o cliente vira {@code encerrado} e a pessoa recebe um e-mail neutro, sem o motivo. */
	public Decisao recusar(long clienteId, SessaoDaEquipe membro, String motivo) {
		var cadastro = ficha(clienteId);
		if (!"pendente".equals(cadastro.situacao())) {
			throw new ErroHttp(409, "O cliente não está pendente ou já foi aprovado ou recusado");
		}
		provisionamento.recusar(clienteId, membro, motivo);
		return new Decisao(
				avisarOCliente(ModelosDeEmail.cadastroRecusado(cadastro.responsavel().email(), cadastro.responsavel().nome(), "recusado:" + clienteId),
						clienteId));
	}

	/**
	 * O aviso à equipe quando o cliente do contexto envia o formulário (D20): "Clínica X enviou o cadastro; N aprovados nos últimos 7 dias". Roda na sessão do cliente (sem camada) e
	 * nunca falha: sem e-mail da equipe configurado, sem carteiro ou sem cota, só deixa de avisar (a fila mostra o cadastro).
	 */
	public boolean avisarEnvioDoFormulario(String clinica) {
		long clienteId = ContextoDoCliente.exigir().valor();
		int aprovados = ativacoes.aprovadosDesde(desdeDoRitmo());
		return envio.avisarAEquipe(para -> ModelosDeEmail.cadastroEnviado(para, clinica, clienteId, aprovados, links.ficha(clienteId)));
	}

	private boolean avisarOCliente(br.com.confirmia.assistente.base.email.Email email, long clienteId) {
		try {
			envio.enviar(email, Classe.OPERACAO);
			return true;
		}
		catch (ErroHttp semEmail) {
			LOG.warn("O e-mail da decisão sobre o cliente {} não saiu", clienteId);
			return false;
		}
	}

	private OffsetDateTime desdeDoRitmo() {
		return OffsetDateTime.now(relogio).minusDays(DIAS_DO_RITMO);
	}

	/** Spec I, I4: algum número do cliente do contexto tem "Serviços e preços" na base (sem número ainda, não preenchida). */
	private boolean baseDaIaPreenchida() {
		return jdbc.sql("SELECT ia_base FROM atendimento_config WHERE ia_base IS NOT NULL").query(String.class).list().stream()
				.anyMatch(SecoesDaBase::temServicos);
	}

	/** Lê o que é do cliente (situação, usuário responsável, formulário, aceites), de dentro dele; vazio se o cliente não existe mais. */
	private Optional<Cadastro> carregar(RepositorioDeAtivacao.Registro registro) {
		return ContextoDoCliente.entrarNoCliente(new IdDoCliente(registro.clienteId()), () -> {
			var cliente = jdbc.sql("SELECT nome, situacao FROM cliente").query((rs, i) -> new String[]{rs.getString("nome"), rs.getString("situacao")})
					.optional();
			if (cliente.isEmpty()) {
				return Optional.<Cadastro>empty();
			}
			var responsavel = jdbc.sql("SELECT nome, login FROM painel_usuario WHERE id = ?").param(registro.responsavelUsuarioId())
					.query((rs, i) -> new Responsavel(rs.getString("nome"), rs.getString("login"))).optional().orElse(new Responsavel("", ""));
			var preenchido = formulario.ler();
			var feitos = aceites.doCliente();
			boolean emDia = termos.vigentes().stream()
					.allMatch(v -> feitos.stream().anyMatch(a -> a.documento().equals(v.codigo()) && a.versao().equals(v.versao())));
			boolean abaixo = FormularioDeAtivacao.FAIXA_ABAIXO_DO_CRITERIO.equals(preenchido.respostas().get(FormularioDeAtivacao.CONVERSAS_POR_DIA));
			return Optional.of(new Cadastro(registro.clienteId(), cliente.get()[0], cliente.get()[1], registro.origem(), registro.nicho(), registro.criadoEm(),
					registro.aprovadoEm(), registro.recusadoEm(), registro.motivoDaRecusa(), registro.aprovadoPor(), responsavel, preenchido, feitos, emDia,
					abaixo, baseDaIaPreenchida()));
		});
	}
}
