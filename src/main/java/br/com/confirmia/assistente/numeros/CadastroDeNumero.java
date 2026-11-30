package br.com.confirmia.assistente.numeros;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.Perfil;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.limites.PortaoDoNumeroNovo;
import br.com.confirmia.assistente.numeros.ModelosDeNumero.NumeroIn;
import br.com.confirmia.assistente.numeros.banco.AtualizacaoDeNumero;
import br.com.confirmia.assistente.numeros.banco.DestinosDeNumero;
import br.com.confirmia.assistente.numeros.banco.ErroDeRegra;
import br.com.confirmia.assistente.numeros.banco.GanchoNumeroCriado;
import br.com.confirmia.assistente.numeros.banco.InstanciaDuplicada;
import br.com.confirmia.assistente.numeros.banco.RepositorioDeNumeros;
import br.com.confirmia.assistente.numeros.conexao.CriacaoDeNumero;
import br.com.confirmia.assistente.numeros.conexao.EstadoDasConexoes;
import br.com.confirmia.assistente.numeros.evolution.InstanciaJaExiste;
import br.com.confirmia.assistente.numeros.evolution.WebhookDosNumeros;

/**
 * Cadastrar, conectar um número novo e atualizar. Nenhuma transação nem conexão fica aberta durante a chamada à Evolution; a checagem e o
 * INSERT do cadastro são uma seção só sob a trava de criação.
 */
@Component
class CadastroDeNumero {

	private final RepositorioDeNumeros repositorio;
	private final DestinosDeNumero destinos;
	private final GanchoNumeroCriado gancho;
	private final WebhookDosNumeros webhook;
	private final EstadoDasConexoes estado;
	private final CriacaoDeNumero criacao;
	private final Perfil perfil;
	private final NumerosDoPerfil doPerfil;
	private final SaidaDosNumeros saida;
	private final PortaoDoNumeroNovo portao;

	CadastroDeNumero(RepositorioDeNumeros repositorio, DestinosDeNumero destinos, GanchoNumeroCriado gancho, WebhookDosNumeros webhook,
			EstadoDasConexoes estado, CriacaoDeNumero criacao, Perfil perfil, NumerosDoPerfil doPerfil, SaidaDosNumeros saida, PortaoDoNumeroNovo portao) {
		this.repositorio = repositorio;
		this.destinos = destinos;
		this.gancho = gancho;
		this.webhook = webhook;
		this.estado = estado;
		this.criacao = criacao;
		this.perfil = perfil;
		this.doPerfil = doPerfil;
		this.saida = saida;
		this.portao = portao;
	}

	/** POST /api/numeros: o número já existente na Evolution passa a ser do bot. */
	NumeroCadastrado cadastrar(NumeroIn corpo) {
		exigirPermitido(corpo);
		long id = estado.naCriacaoCom(() -> {
			if (repositorio.instanciaExiste(corpo.instancia())) {
				throw new ErroHttp(409, "Conexão já cadastrada");
			}
			// conectar-novo em andamento com o mesmo nome: a instância é a que ele está criando
			if (estado.emCriacao(corpo.instancia())) {
				throw new ErroHttp(409, "Conexão sendo criada pelo painel");
			}
			try {
				return portao.inserirSobOTeto(() -> repositorio.inserir(corpo.instancia(), corpo.apelido(), corpo.destino()));
			}
			catch (InstanciaDuplicada duplicada) {
				throw new ErroHttp(409, "Conexão já cadastrada");
			}
		});
		gancho.numeroCriado(id, perfil.atendimento());
		boolean sincronizado = webhook.sincronizar(corpo.instancia());
		return new NumeroCadastrado(saida.de(repositorio.achar(id).orElseThrow()), sincronizado);
	}

	/** POST /api/numeros/conectar-novo: cria a instância na Evolution, grava o número e devolve o QR. */
	ConexaoNova conectarNovo(NumeroIn corpo) {
		exigirPermitido(corpo);
		CriacaoDeNumero.Criado criado;
		try {
			criado = criacao.conectarNovo(corpo.instancia(), corpo.apelido(), corpo.destino());
		}
		catch (InstanciaJaExiste jaExiste) {
			throw new ErroHttp(409, "Conexão já existe no assistente ou no serviço de WhatsApp: se ela foi criada fora do "
					+ "painel, cadastre-a em POST /api/numeros");
		}
		gancho.numeroCriado(criado.id(), perfil.atendimento());
		return new ConexaoNova(saida.de(doPerfil.numeroExistente(criado.id())), criado.qr());
	}

	/** PATCH /api/numeros/{id}. */
	NumeroSaida atualizar(long id, AtualizacaoDeNumero campos) {
		var atual = doPerfil.numeroExistente(id);
		if (campos.destino().enviado() && campos.destino().valor() != null) {
			destinos.validar(campos.destino().valor(), perfil.atendimento());
		}
		if (!atual.ativo() && Boolean.TRUE.equals(campos.ativo().valor()) && campos.ativo().enviado()) {
			// Reativar também conta no limite de números ativos (spec C, D14; spec O, O7: o limite é o da função "Números de WhatsApp"): mesma contagem e mesmo lock do cadastro; e exige o termo de risco aceito
			portao.conferirAceiteDaReativacao();
			portao.inserirSobOTeto(() -> {
				repositorio.atualizar(id, campos);
				return null;
			});
		}
		else {
			repositorio.atualizar(id, campos);
		}
		return saida.de(doPerfil.numeroExistente(id));
	}

	private void exigirPermitido(NumeroIn corpo) {
		recusarInstanciaDeOutroPerfil(corpo.instancia());
		// Cliente novo (spec C, D14): prefixo da instância, limite de números e termo de risco, antes de qualquer chamada à Evolution
		portao.conferir(corpo.instancia());
		if (corpo.destino() != null) {
			destinos.validar(corpo.destino(), perfil.atendimento());
		}
	}

	private void recusarInstanciaDeOutroPerfil(String instancia) {
		if (perfil.daInstancia(instancia)) {
			return;
		}
		String prefixo = Perfil.PREFIXO_INSTANCIA_ATENDIMENTO;
		if (perfil.atendimento()) {
			throw new ErroDeRegra(422, "No atendimento, o identificador da conexão começa por '" + prefixo + "'");
		}
		throw new ErroDeRegra(422, "Conexões " + prefixo + "* são do atendimento: use outro identificador");
	}
}
