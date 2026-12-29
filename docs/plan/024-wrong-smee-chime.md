# Item 24: A wrong SMEE chime

**State:** partly done (`d6f8ffe`), not on the phone when written.

## The problem

"says SMEE chime on NTT 5 train" (Tue Oct 27, 10:04 pm).
NTT is short for new technology train.

Arriving at 3 Av-149 St, a single 0.29 s tone at 523 Hz confirmed a closing as the SMEE chime,
and the 2's and 5's fleets weren't in `car_models`, so it was shown.

## What was fixed

The 4 and 5 are now listed as R142 and R142A, and the 6 as R62A and R142A.
A SMEE chime on the 2 or 5 says nothing, and the 6 names its model.
Over the 37 rides with legs, the only other change is the 6 being named.

## What's left

- The N, Q, R, and W fleets aren't listed.
- The classifier is noisy:
  requiring both of a family's pitches lost half the confirmed chimes (the 1's are often 641 Hz alone),
  and one-pitch SMEE tones are as often wrong as right (523 Hz alone on the N and W's R160s, 0.8 s long).
  It needs a better feature than pitch votes.
- Item 46 has more wrong chimes.
