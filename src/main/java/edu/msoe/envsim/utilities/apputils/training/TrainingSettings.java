package edu.msoe.envsim.utilities.apputils.training;

/**
 * How the Lab's training goes about it.
 *
 * @param populationSize     How many brains are tried in each generation
 * @param copiesPerTrial     How many copies of the agent being trained go into the arena together, each with the brain being tried.
 *                           More copies make a brain's score less down to luck.
 * @param trialLengthInTicks How long each trial lasts, unless every copy dies sooner
 * @param startsHungry       Whether the copies start each trial with too little energy to live through it without eating, instead of the energy they were designed with
 * @param mutationChance     The chance of each of a child brain's weights being changed from its parent's
 * @param mutationSize       How far a changed weight can move, either way
 * @param generationLimit    The generation training stops after, or 0 to keep going until it is stopped
 */
public record TrainingSettings(int populationSize, int copiesPerTrial, int trialLengthInTicks, boolean startsHungry, double mutationChance,
                               double mutationSize, int generationLimit) {
}
